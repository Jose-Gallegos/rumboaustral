"""Publish the signed Android release to GitHub and ganaderos.cl from Windows."""
import argparse
import hashlib
import json
from html import escape
from zipfile import ZipFile
import os
import re
import subprocess
from datetime import date
from pathlib import Path

REPO = 'Jose-Gallegos/rumboaustral'
HOST = 'bovino-web'
DEST = '/var/www/html/rumboaustral'
URL = 'https://ganaderos.cl/rumboaustral/'
DOWNLOAD = f'https://github.com/{REPO}/releases/latest/download/RumboAustral.apk'
CERT = '806fb846c07e96f4864a50cb384cb8e43b95edddc218c52a140c12f6727ec0a8'
GRADLE = Path('app/build.gradle.kts')
PAGE = Path('web/rumboaustral/index.html')


def run(*args, capture=False):
    result = subprocess.run(args, check=True, stdout=subprocess.PIPE if capture else None)
    if capture:
        return result.stdout.decode('utf-8', errors='replace').strip()


def read(*args):
    return run(*args, capture=True)


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def replace(text, pattern, value):
    require(len(re.findall(pattern, text)) == 1, f'Campo ausente o duplicado: {pattern}')
    return re.sub(pattern, lambda _: value, text)


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


ASSET = Path("app/src/main/assets/release-notes.md")
LOG = Path("CHANGELOG.md")


def render(version, notes):
    require(notes and "[Completar]" not in notes, "Completa las novedades antes de publicar.")
    html = [f'<details open><summary>Novedades de la versión {version}</summary>']
    listing = False
    for line in notes.splitlines():
        if listing and not line.startswith("- "):
            html.append("</ul>")
            listing = False
        if line.startswith("- "):
            if not listing:
                html.append("<ul>")
            listing = True
            html.append(f"<li>{escape(line[2:])}</li>")
        elif line.startswith("## "):
            html.append(f"<h3>{escape(line[3:])}</h3>")
        elif line.strip():
            html.append(f"<p>{escape(line)}</p>")
    if listing:
        html.append("</ul>")
    html.append("</details>")
    return "\n".join(html)


def documents(version, notes):
    page = replace(PAGE.read_text("utf8"), r"(?s)<!-- news -->.*?<!-- /news -->",
                   "<!-- news -->\n" + render(version, notes) + "\n<!-- /news -->")
    require(f'href="{DOWNLOAD}"' in page, "Revisa el enlace de descarga de GitHub.")
    log = LOG.read_text("utf8")
    tag = "v" + version
    require(f"## [{tag}]" not in log, "Version duplicada en CHANGELOG.")
    body = re.sub("^## ", "### ", notes, flags=re.M)
    entry = f"## [{tag}](https://github.com/{REPO}/releases/tag/{tag}) — {date.today()}\n\n{body}"
    return page, replace(log, "<!-- releases -->", "<!-- releases -->\n\n" + entry)


def validate(apk, version, code, notes):
    sdk = Path(os.getenv('ANDROID_HOME') or Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk')
    tools = sdk / 'build-tools/37.0.0'
    signature = read(str(tools / 'apksigner.bat'), 'verify', '--print-certs', apk)
    require('certificate SHA-256 digest: ' + CERT in signature, 'Firma distinta de v1.0.')
    info = read(str(tools / 'aapt.exe'), 'dump', 'badging', apk)
    require(f"package: name='cl.bovinoapp.rumboaustral' versionCode='{code}' versionName='{version}'" in info,
            'Paquete o version incorrectos.')
    with ZipFile(apk) as archive:
        require(archive.read("assets/release-notes.md").decode("utf8").strip().splitlines() == notes.splitlines(),
                "El APK no contiene las notas esperadas.")


def prepare(version, code, notes, source, apk, dry):
    page, log = documents(version, notes)
    source = replace(source, r'versionCode = \d+', f'versionCode = {code}')
    source = replace(source, r'versionName = "[\d.]+"', f'versionName = "{version}"')
    if dry:
        metadata(page, version, 0, "0" * 64)
        print(f"Simulacion local: v{version}, versionCode {code}, {apk}")
        print("Pruebas y firma -> commit y tag -> borrador GitHub -> Latest -> SHA-256 y web")
        print(notes)
        return
    originals = {p: p.read_bytes() for p in (GRADLE, ASSET, PAGE, LOG)}
    try:
        GRADLE.write_bytes(source.encode())
        ASSET.write_bytes((notes + "\n").encode())
        run(str(Path('gradlew.bat').resolve()), ':app:testDebugUnitTest', ':app:assembleRelease', '--console=plain')
        built = Path('app/build/outputs/apk/release/app-release.apk')
        validate(built, version, code, notes)
        apk.parent.mkdir(parents=True, exist_ok=True)
        apk.write_bytes(built.read_bytes())
        digest = sha(apk)
        page = metadata(page, version, apk.stat().st_size, digest)
        PAGE.write_bytes(page.encode())
        LOG.write_bytes(log.encode())
    except BaseException:
        for path, content in originals.items():
            path.write_bytes(content)
        raise
    run('git', 'commit', '-m', f'Release Rumbo Austral {version}', '--', *originals)


def metadata(page, version, length, digest):
    size = f'{length / 1e6:.1f}'.replace('.', ',')
    page = replace(page, r'Versión [\d.]+ · [\d,]+ MB', f'Versión {version} · {size} MB')
    page = replace(page, r'Huella SHA-256 del APK del [^<]+',
                   f'Huella SHA-256 del APK del {date.today():%d/%m/%Y}')
    return replace(page, r'<code>[a-f0-9]{64}</code>', f'<code>{digest}</code>')


def release(tag):
    data = read("gh", "api", f"repos/{REPO}/releases", "--paginate", "--jq",
                f'.[] | select(.tag_name == "{tag}") | {{draft, prerelease, assets}}')
    return json.loads(data) if data else None


def publish_github(tag, apk, notes):
    opts = ["--repo", REPO]
    current = release(tag)
    if current is None:
        run("gh", "release", "create", tag, apk, *opts, "--verify-tag", "--draft",
            "--title", f"Rumbo Austral {tag[1:]}", "--notes-file", notes)
    elif current["draft"] and not current["assets"]:
        run("gh", "release", "upload", tag, apk, *opts)
    current = release(tag)
    assets = [a for a in current["assets"] if a["name"] == apk.name] if current else []
    require(len(assets) == 1 and not current.get("prerelease"),
            "Revisa los adjuntos del release.")
    require(assets[0].get("digest") == "sha256:" + sha(apk),
            "El APK de GitHub no coincide. No se sobrescribe.")
    if current["draft"]:
        run("gh", "release", "edit", tag, *opts, "--draft=false", "--latest")
    latest = read("gh", "api", f"repos/{REPO}/releases/latest", "--jq", ".tag_name")
    require(latest == tag, "Latest apunta a otra version. No se modifica el sitio.")
    check = apk.with_name("verify-github.apk")
    run("curl.exe", "-fsSL", "--retry", "2", DOWNLOAD, "-o", check)
    require(sha(check) == sha(apk), "La descarga publica no coincide. Reintenta con --resume.")
    check.unlink()


def check_redirect():
    response = read("curl.exe", "-sSI", "-o", os.devnull, "-w",
                    "%{http_code} %{redirect_url}", URL + "RumboAustral.apk")
    require(response == "302 " + DOWNLOAD, "Revisa el 302 de Apache en web/rumboaustral/.htaccess.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("version")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--dry-run", action="store_true", help="Validacion local sin escrituras ni red")
    mode.add_argument("--resume", action="store_true", help="Continuar desde el commit de release")
    args = parser.parse_args()
    version = args.version
    require(re.fullmatch(r'(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)', version), 'Usa X.Y.Z')
    tag = 'v' + version
    path = Path(f'scripts/release/{tag}.md')
    require(path.is_file(), f'Copia scripts/release/TEMPLATE.md a {path} y completa las notas.')
    notes = path.read_text('utf-8-sig').strip()
    apk = Path('build') / tag / 'RumboAustral.apk'
    source = GRADLE.read_text('utf-8')
    old = re.search(r'versionName = "([\d.]+)"', source)[1]
    code = int(re.search(r'versionCode = (\d+)', source)[1])
    if not args.resume:
        require(tuple(map(int, version.split('.'))) > tuple(map(int, old.split('.'))),
                'La version debe aumentar. Para continuar usa --resume.')
        code += 1
        if args.dry_run:
            return prepare(version, code, notes, source, apk, True)
    require(not read('git', 'status', '--porcelain'), 'Guarda los cambios en Git antes de publicar.')
    require(read('git', 'branch', '--show-current') == 'main', 'Publica desde main.')
    require(read('git', 'remote', 'get-url', 'origin') in
            (f'https://github.com/{REPO}.git', f'git@github.com:{REPO}.git'), 'Revisa origin.')
    run('git', 'fetch', 'origin', '--tags')
    run('git', 'merge-base', '--is-ancestor', 'origin/main', 'HEAD')
    tagged = read('git', 'tag', '--list', tag)
    if args.resume:
        require(old == version and read('git', 'log', '-1', '--format=%s') == f'Release Rumbo Austral {version}',
                "Se requiere el commit original de release en HEAD.")
        require(apk.is_file() and f'<code>{sha(apk)}</code>' in PAGE.read_text('utf8'),
                "Recupera el APK original con la huella del HTML.")
        validate(apk, version, code, notes)
        if tagged:
            require(read("git", "rev-list", "-1", tag) == read("git", "rev-parse", "HEAD"),
                    "El tag apunta a otro commit.")
    else:
        require(not tagged, 'El tag ya existe.')
    run('gh', 'repo', 'view', REPO, '--json', 'viewerPermission')
    run('ssh', '-n', HOST, f'test -f {DEST}/index.html && sudo -n true')
    check_redirect()
    if not args.resume:
        prepare(version, code, notes, source, apk, False)
    if not tagged:
        run('git', 'tag', '-a', tag, '-m', f'Rumbo Austral {version}')
    run('git', 'push', '--atomic', 'origin', 'main', f'refs/tags/{tag}')
    publish_github(tag, apk, path)
    deploy()
    check_redirect()
    print(sha(apk), URL, f'https://github.com/{REPO}/releases/tag/{tag}')


def deploy():
    stage = read('ssh', '-n', HOST, 'mktemp -d /tmp/rumboaustral.XXXXXXXX')
    require(re.fullmatch(r'/tmp/rumboaustral\.[a-zA-Z0-9]+', stage), 'Ruta temporal inesperada.')
    icon = PAGE.with_name('icono.png')
    run('scp', PAGE, icon, f'{HOST}:{stage}/')
    steps = [f'cd {stage}']
    files = [(icon, icon.name), (PAGE, PAGE.name)]
    for file, name in files:
        steps += [f'echo {sha(file)} {file.name} | sha256sum -c -',
                  f'sudo -n install -m 644 {file.name} {DEST}/.{name}.new',
                  f'sudo -n restorecon {DEST}/.{name}.new']
    for _, name in files:
        steps.append(f'sudo -n mv {DEST}/.{name}.new {DEST}/{name}')
    steps += [f'unlink {file.name}' for file, _ in files] + [f'rmdir {stage}']
    run('ssh', '-n', HOST, ' && '.join(steps))
    for file, name in files:
        check = Path('build') / ('verify-' + name)
        run('curl.exe', '-fsSL', '--retry', '2', URL + name, '-o', check)
        require(sha(check) == sha(file), f'Verifica {URL}{name} y usa --resume.')
        check.unlink()


if __name__ == '__main__':
    main()

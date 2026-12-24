"""Publish the signed Android release to GitHub and ganaderos.cl from Windows."""
import argparse
import hashlib
import os
import re
import subprocess
from datetime import date
from pathlib import Path

REPO = 'Jose-Gallegos/rumboaustral'
HOST = 'bovino-web'
DEST = '/var/www/html/rumboaustral'
URL = 'https://ganaderos.cl/rumboaustral/'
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


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('version')
    version = parser.parse_args().version
    require(re.fullmatch(r'(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)', version), 'Usa X.Y.Z')
    tag = 'v' + version
    notes = Path(f'scripts/release/{tag}.md')
    require(not read('git', 'status', '--porcelain'), 'Guarda los cambios en Git antes de publicar.')
    require(read('git', 'branch', '--show-current') == 'main', 'Publica desde main.')
    require(read('git', 'remote', 'get-url', 'origin') in
            (f'https://github.com/{REPO}.git', f'git@github.com:{REPO}.git'), 'Revisa origin.')
    run('git', 'fetch', 'origin', '--tags')
    run('git', 'merge-base', '--is-ancestor', 'origin/main', 'HEAD')
    require(not read('git', 'tag', '--list', tag), 'El tag ya existe.')
    run('gh', 'repo', 'view', REPO, '--json', 'viewerPermission')
    run('ssh', '-n', HOST, f'test -f {DEST}/index.html && sudo -n true')
    source = GRADLE.read_text('utf-8')
    old = re.search(r'versionName = "([\d.]+)"', source)[1]
    require(tuple(map(int, version.split('.'))) > tuple(map(int, old.split('.'))) + (0,) * (2-old.count('.')),
            'La version debe aumentar.')
    code = int(re.search(r'versionCode = (\d+)', source)[1]) + 1
    source = replace(source, r'versionCode = \d+', f'versionCode = {code}')
    source = replace(source, r'versionName = "[\d.]+"', f'versionName = "{version}"')
    sdk = Path(os.getenv('ANDROID_HOME') or Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk')
    tools = sdk / 'build-tools/37.0.0'
    apk = Path(f'build/RumboAustral-{tag}.apk')
    original = GRADLE.read_bytes()
    try:
        GRADLE.write_bytes(source.encode())
        run(str(Path('gradlew.bat').resolve()), ':app:testDebugUnitTest', ':app:assembleRelease', '--console=plain')
        built = Path('app/build/outputs/apk/release/app-release.apk')
        signature = read(str(tools / 'apksigner.bat'), 'verify', '--print-certs', built)
        require('certificate SHA-256 digest: ' + CERT in signature, 'Firma distinta de v1.0.')
        info = read(str(tools / 'aapt.exe'), 'dump', 'badging', built)
        require(f"package: name='cl.bovinoapp.rumboaustral' versionCode='{code}' versionName='{version}'" in info,
                'Paquete o version incorrectos.')
        apk.parent.mkdir(exist_ok=True)
        apk.write_bytes(built.read_bytes())
        digest = sha(apk)
        page = PAGE.read_text('utf-8')
        size = f'{apk.stat().st_size / 1e6:.1f}'.replace('.', ',')
        page = replace(page, r'Versión [\d.]+ · [\d,]+ MB', f'Versión {version} · {size} MB')
        page = replace(page, r'Huella SHA-256 del APK del [^<]+',
                       f'Huella SHA-256 del APK del {date.today():%d/%m/%Y}')
        page = replace(page, r'<code>[a-f0-9]{64}</code>', f'<code>{digest}</code>')
    except BaseException:
        GRADLE.write_bytes(original)
        raise
    PAGE.write_bytes(page.encode())
    run('git', 'commit', '-m', f'Release Rumbo Austral {version}', '--', GRADLE, PAGE)
    run('git', 'tag', '-a', tag, '-m', f'Rumbo Austral {version}')
    run('git', 'push', '--atomic', 'origin', 'main', f'refs/tags/{tag}')
    gh = ['gh', 'release']
    options = ['--repo', REPO]
    details = ['--notes-file', notes] if notes.exists() else ['--generate-notes']
    run(*gh, 'create', tag, apk, *options, '--verify-tag', '--draft', '--title',
        f'Rumbo Austral {version}', *details)
    remote_hash = read('gh', 'api', f'repos/{REPO}/releases', '--jq',
                       f'.[] | select(.tag_name == "{tag}") | .assets[0].digest')
    require(remote_hash == 'sha256:' + digest, 'Revisa el APK del borrador en GitHub.')
    stage = read('ssh', '-n', HOST, 'mktemp -d /tmp/rumboaustral.XXXXXXXX')
    require(re.fullmatch(r'/tmp/rumboaustral\.[a-zA-Z0-9]+', stage), 'Ruta temporal inesperada.')
    icon = PAGE.with_name('icono.png')
    run('scp', apk, PAGE, icon, f'{HOST}:{stage}/')
    steps = [f'cd {stage}']
    files = [(apk, 'RumboAustral.apk'), (icon, icon.name), (PAGE, PAGE.name)]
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
        require(sha(check) == sha(file), f'Verifica {URL}{name} antes de publicar el borrador.')
        check.unlink()
    run(*gh, 'edit', tag, *options, '--draft=false', '--latest')
    print(digest, URL, f'https://github.com/{REPO}/releases/tag/{tag}')


if __name__ == '__main__':
    main()

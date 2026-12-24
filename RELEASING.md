# Publicar Rumbo Austral

El comando de publicación sube todos los commits locales de `main`, crea un tag y un
release público y reemplaza la descarga de [Ganaderos.cl](https://ganaderos.cl/rumboaustral/).
Reserva la publicación para una sola persona a la vez.

## Elegir el número

Usa tres números sin el prefijo `v` en el comando. Desde 1.1.0, elige 1.1.1 para
correcciones, 1.2.0 para funciones compatibles o 2.0.0 para cambios incompatibles.
El script exige una versión superior, incrementa `versionCode` en uno y escribe
`versionName`. Deja esos campos en su valor anterior hasta publicar.

## Preparar el equipo

- Windows, Python 3.11 o posterior, Git, GitHub CLI, OpenSSH y curl.exe.
- JDK de Android Studio o `JAVA_HOME`, Android SDK 37 y Build Tools 37.0.0
  en `ANDROID_HOME` o `%LOCALAPPDATA%\Android\Sdk`.
- Configura en `local.properties` o en el entorno `MAPBOX_ACCESS_TOKEN`,
  `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` y
  `RELEASE_KEY_PASSWORD`. Usa la clave de v1.0 y guarda sus respaldos fuera de Git.
- Comprueba que Git y `gh` pueden publicar en el repositorio y que el alias SSH
  `bovino-web` permite instalar archivos con sudo sin contraseña.

```powershell
gh auth status
ssh bovino-web "sudo -n true && test -f /var/www/html/rumboaustral/index.html"
git switch main
git pull --ff-only
git log --oneline v1.1.0..HEAD
```

Sustituye el tag por el último publicado. Revisa las funciones en un teléfono,
incluido el uso sin conexión. Las pruebas automáticas de publicación son unitarias.

## Preparar las novedades y simular

Ejemplo para la siguiente versión con funciones nuevas, desde la raíz del proyecto.

```powershell
Copy-Item scripts/release/TEMPLATE.md scripts/release/v1.2.0.md
```

Edita la copia en UTF-8. Describe qué puede hacer el usuario y elimina las secciones
vacías. Usa títulos `## `, viñetas `- ` y párrafos de texto plano, una línea por
elemento. Consulta [el ejemplo de 1.1.0](scripts/release/v1.1.0.md).
Las notas son obligatorias para que los cuatro destinos coincidan.

```powershell
.\scripts\release\publish-release.bat 1.2.0 --dry-run
python -B -m unittest discover -s scripts/release
```

La simulación comprueba versión, notas y plantillas locales, incluso antes del
commit. No escribe archivos, compila ni comprueba credenciales o conexiones.

## Publicar

```powershell
git add -- scripts/release/v1.2.0.md
git commit -m "Documenta novedades de 1.2.0"
git status --short
git log --oneline origin/main..HEAD
.\scripts\release\publish-release.bat 1.2.0
```

La publicación exige un árbol limpio. El script incorpora las notas al APK,
ejecuta las pruebas, compila y valida firma, paquete, versión y notas. Actualiza
[CHANGELOG.md](CHANGELOG.md) y el HTML, crea el commit y sube rama y tag juntos.
En GitHub crea un borrador con las notas y el adjunto estable `RumboAustral.apk`.
Comprueba su SHA-256 y marca el release como Latest. Descarga el APK público
desde GitHub, compara la huella y publica solo el ícono y el HTML en Ganaderos.cl.
Verifica ambos archivos y la redirección 302 de la URL anterior.
El diálogo de novedades se muestra tras actualizar
y aceptar la ubicación. Al cerrarlo queda leído para esa versión.

## Verificar y recuperar

```powershell
gh release view v1.2.0
gh release list --limit 3
Get-FileHash build/v1.2.0/RumboAustral.apk -Algorithm SHA256
git status -sb
```

Comprueba la versión y huella en la página, la descarga y las notas en GitHub.
Instala sobre la versión previa y verifica que los datos se conservan y que el
diálogo, una vez cerrado, no reaparece.

- **Antes del commit.** Revisa `git diff`. Si falla el build, el script restaura
  los archivos fuente. Corrige el problema y repite el comando normal. Si falló
  el propio commit y los cuatro archivos quedaron preparados, verifica sus cambios
  y el APK antes de confirmar solo esos archivos con el mensaje exacto
  `Release Rumbo Austral 1.2.0`.
- **Después del commit.** Conserva el commit de publicación en HEAD y el APK en
  `build/`. Evita limpiar el proyecto. Si falta el APK, recupera el adjunto original
  con `gh release download v1.2.0 -D build/v1.2.0 -p RumboAustral.apk`.
  Resuelve el problema de conexión o permisos y ejecuta:

```powershell
.\scripts\release\publish-release.bat 1.2.0 --resume
```

La recuperación vuelve a comprobar la firma y la huella, reutiliza el commit,
el tag y el borrador si existen, y vuelve a desplegar los mismos archivos.
Si hay un adjunto incompleto o distinto, detente y revisa el borrador. Nunca
muevas un tag publicado. Si GitHub ya publicó la versión y falta actualizar la
página, usa también `--resume`. El enlace estable puede entregar el nuevo APK
mientras el sitio aún muestra la huella anterior. El script exige que Latest
coincida con la versión que se está recuperando. Para restaurar solo el sitio consulta la
[guía web](web/rumboaustral/README.md). Una corrección del APK ya publicado
requiere una versión superior.

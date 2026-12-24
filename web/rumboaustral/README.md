# Página de descarga de Rumbo Austral

Esta carpeta contiene los archivos fuente de [ganaderos.cl/rumboaustral/](https://ganaderos.cl/rumboaustral/).
El APK firmado se genera por separado y se sube al servidor junto a la página.
El enlace relativo `href="RumboAustral.apk"` funciona porque los tres archivos
quedan en el mismo directorio del sitio, `/var/www/html/rumboaustral/`.

| Origen en el proyecto | Nombre en el sitio |
| --- | --- |
| `web/rumboaustral/index.html` | `index.html` |
| `web/rumboaustral/icono.png` | `icono.png` |
| `app/build/outputs/apk/release/app-release.apk` | `RumboAustral.apk` |

## Publicar una versión

Desde la raíz, con `main` limpia y todos los cambios confirmados, ejecuta en Windows
(reemplaza el número por la versión nueva):

```powershell
.\scripts\release\publish-release.bat 1.1.0
```

Requiere Python 3.11+, JDK de Android Studio, Android Build Tools 37.0.0, firma
de release y token de Mapbox configurados, Git, GitHub CLI autenticada, curl y
acceso SSH a `bovino-web` con sudo. Si existe `scripts/release/vX.Y.Z.md` en el
commit, se usa como notas. En otro caso GitHub genera las notas.

El script aumenta `versionCode`, ejecuta las pruebas unitarias, compila y comprueba
la firma y versión, actualiza el HTML y sube a GitHub los commits de main y el tag.
Verifica el APK del borrador, publica y comprueba los archivos por HTTPS y marca
el release como último. Si falla después de subir el tag, revisa el estado del
borrador y del sitio antes de continuar manualmente con el mismo APK de
`build/RumboAustral-vX.Y.Z.apk`. No vuelvas a incrementar la versión.

## Publicación manual del sitio

1. Genera el APK de release con `.\gradlew.bat :app:assembleRelease` desde la raíz del proyecto.
   Comprueba la firma con `apksigner verify --print-certs` sobre el APK generado.
2. Actualiza en `index.html` la versión, el tamaño, la fecha y la huella SHA-256.
   En PowerShell, obtén la huella con `Get-FileHash app/build/outputs/apk/release/app-release.apk -Algorithm SHA256`.
3. Sube el APK firmado y el ícono con los nombres de la tabla. Publica el HTML al final.
4. Descarga el [APK público](https://ganaderos.cl/rumboaustral/RumboAustral.apk)
   desde la página y compara su SHA-256 con la del archivo local y la indicada en la página.

Para probar el botón localmente, copia el APK firmado a `web/rumboaustral/RumboAustral.apk`.
Git ignora esa copia. Sin ella, el enlace solo funciona en el sitio publicado.

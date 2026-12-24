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

Sigue la [guía de publicación](../../RELEASING.md). El script actualiza la versión,
el tamaño, la fecha, la huella y las novedades entre los marcadores HTML de
`news`. Conserva esos marcadores al editar la página.

## Publicación manual del sitio

1. Recupera el APK firmado original de GitHub Releases o de `build/RumboAustral-vX.Y.Z.apk`.
   Comprueba la firma con `apksigner verify --print-certs` sobre el APK generado.
2. Actualiza en `index.html` la versión, el tamaño, la fecha y la huella SHA-256.
   En PowerShell, obtén la huella con `Get-FileHash app/build/outputs/apk/release/app-release.apk -Algorithm SHA256`.
3. Sube el APK firmado y el ícono con los nombres de la tabla. Publica el HTML al final.
4. Descarga el [APK público](https://ganaderos.cl/rumboaustral/RumboAustral.apk)
   desde la página y compara su SHA-256 con la del archivo local y la indicada en la página.

Para probar el botón localmente, copia el APK firmado a `web/rumboaustral/RumboAustral.apk`.
Git ignora esa copia. Sin ella, el enlace solo funciona en el sitio publicado.

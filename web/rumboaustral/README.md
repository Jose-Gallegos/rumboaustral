# Descargas de Rumbo Austral

[Ganaderos.cl](https://ganaderos.cl/rumboaustral/) presenta las novedades,
la instalación y la huella SHA-256. El botón descarga el adjunto
[`RumboAustral.apk` de GitHub Releases](https://github.com/Jose-Gallegos/rumboaustral/releases/latest/download/RumboAustral.apk).
Mantén ese nombre en cada versión. En v1.1.0 se conserva también el adjunto
con el nombre anterior para mantener los enlaces históricos.

## Publicación

Sigue la [guía de publicación](../../RELEASING.md). El script actualiza los
datos del APK y las novedades entre los marcadores HTML de `news`. Solo envía
`icono.png` e `index.html` a `/var/www/html/rumboaustral/` en `bovino-web`.
La descarga funciona incluso al abrir el HTML localmente con conexión.

## Configuración y recuperación de Apache

El archivo [`.htaccess`](.htaccess) de esta carpeta se instala una vez en el mismo
directorio del servidor. Requiere `mod_alias` y permiso para directivas de tipo
`FileInfo`. Si ya hay otras reglas, conserva las existentes al incorporar esta.
La URL antigua devuelve un 302 hacia GitHub. No subas el APK a Apache.

Para restaurar el sitio, toma la página y el ícono de la versión que coincide con
Latest, verifica la redirección y publica el HTML al final. Para v1.1.0 usa el
HTML posterior a la migración a GitHub. Comprueba la cabecera Location y la
huella de la descarga completa desde PowerShell:

```powershell
curl.exe -fsSI https://ganaderos.cl/rumboaustral/RumboAustral.apk
curl.exe -fsSL https://ganaderos.cl/rumboaustral/RumboAustral.apk -o "$env:TEMP/RumboAustral-check.apk"
Get-FileHash "$env:TEMP/RumboAustral-check.apk" -Algorithm SHA256
```

@echo off
setlocal
cd /d "%~dp0..\.."
if not defined JAVA_HOME set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
python scripts\release\publish.py %*
exit /b %errorlevel%

@echo off
rem ============================================================
rem  HALLEY-7 - Inicio del sistema completo
rem
rem  Doble clic, o desde la carpeta del proyecto:  iniciar.bat
rem
rem  Antes de usarlo (una sola vez):
rem   1) MySQL Server instalado y encendido.
rem   2) En MySQL Workbench ejecutar db\database.sql y despues db\c4_concurrencia.sql
rem   3) Copiar config\config.properties.example como config\config.properties
rem      y escribir tu usuario y clave de MySQL (este script lo copia por ti).
rem
rem  Este archivo solo comprueba lo necesario y arranca el programa principal
rem  de Java; Java es quien ejecuta Haskell y Prolog cuando hace falta.
rem ============================================================
setlocal
cd /d "%~dp0"

rem Para que las tildes se vean bien en la consola.
chcp 65001 >nul
set "MAVEN_OPTS=-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"

echo.
echo === HALLEY-7: comprobando programas necesarios ===

set "FALTA="
call :comprobar java   "Java 17 o superior - winget install Microsoft.OpenJDK.21"
call :comprobar mvn    "Maven - descargalo de https://maven.apache.org/download.cgi y agrega su carpeta bin al PATH"
call :comprobar swipl  "SWI-Prolog - winget install SWI-Prolog.SWI-Prolog"
call :comprobar runghc "Haskell GHC, incluye runghc - https://www.haskell.org/ghcup/"

if defined FALTA (
    echo.
    echo Instala lo que falta, cierra esta ventana, abre una nueva y vuelve a ejecutar iniciar.bat
    goto :fin_con_error
)

rem Archivo de configuracion con la clave de MySQL.
if not exist "config\config.properties" (
    copy "config\config.properties.example" "config\config.properties" >nul
    echo.
    echo Acabo de crear config\config.properties.
    echo Abrelo, escribe tu usuario y clave de MySQL ^(bd.usuario y bd.clave^), guardalo
    echo y vuelve a ejecutar iniciar.bat
    start notepad "config\config.properties"
    goto :fin_con_error
)

echo Todo listo. Iniciando Halley-7...
echo.

rem Compila y arranca el programa principal (menu de consola).
cd java
call mvn -q compile org.codehaus.mojo:exec-maven-plugin:3.1.0:java -Dexec.mainClass=halley7.Principal
if errorlevel 1 (
    cd ..
    goto :fin_con_error
)
cd ..
goto :fin

:comprobar
where %1 >nul 2>&1
if errorlevel 1 (
    echo   [FALTA] %~2
    set "FALTA=1"
) else (
    echo   [ok]    %1
)
exit /b 0

:fin_con_error
echo.
pause
exit /b 1

:fin
endlocal
exit /b 0

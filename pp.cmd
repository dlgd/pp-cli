@echo off
rem SPDX-License-Identifier: Apache-2.0
rem pp - inspect, change and verify Portfolio Performance XML files headlessly (Windows; pp on Linux and macOS).
rem
rem Runs pp-cli.jar: the one next to this script in a release, else build\libs\pp-cli.jar of a source checkout (built
rem when missing; after changing the sources run gradlew.bat assemble). Java: %PP_JAVA%, else the one bundled with
rem Portfolio Performance, else %JAVA_HOME%, else java on the PATH (21 or newer). The jar finds PP itself
rem (%PP_PLUGINS% overrides). Put this folder on your PATH to type "pp" anywhere.
setlocal EnableExtensions

set "HERE=%~dp0"
set "JAR=%HERE%pp-cli.jar"
if not exist "%JAR%" set "JAR=%HERE%build\libs\pp-cli.jar"
if not exist "%JAR%" call :build || exit /b 1

set "JAVA="
if defined PP_JAVA set "JAVA=%PP_JAVA%"
if not defined JAVA if defined PP_PLUGINS call :bundled "%PP_PLUGINS%"
if not defined JAVA if defined LOCALAPPDATA call :bundled "%LOCALAPPDATA%\Programs\PortfolioPerformance\plugins"
if not defined JAVA if defined ProgramFiles call :bundled "%ProgramFiles%\PortfolioPerformance\plugins"
if not defined JAVA if defined ProgramFiles call :bundled "%ProgramFiles%\Portfolio Performance\plugins"
if not defined JAVA if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"
if not defined JAVA (
  where java >nul 2>nul || (
    echo pp: no Java found: install Java 21 or newer, or set PP_JAVA to a java.exe 1>&2
    exit /b 1
  )
  set "JAVA=java"
)

"%JAVA%" -jar "%JAR%" %*
exit /b %ERRORLEVEL%

:bundled
for /d %%D in ("%~1\name.abuchen.zulu.jre.*") do (
  if exist "%%~D\jre\bin\java.exe" set "JAVA=%%~D\jre\bin\java.exe"
)
exit /b 0

:build
pushd "%HERE%"
call gradlew.bat --quiet --console=plain assemble 1>&2
set "STATUS=%ERRORLEVEL%"
popd
if not "%STATUS%"=="0" (
  echo pp: build failed 1>&2
  exit /b 1
)
exit /b 0

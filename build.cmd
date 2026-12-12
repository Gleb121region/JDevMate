@echo off
rem Build JDevMate for JDeveloper 12c. No external build dependencies are used.
setlocal EnableExtensions DisableDelayedExpansion

for %%I in ("%~dp0.") do set "PROJECT_DIR=%%~fI"
if not defined JDEV_HOME if defined ORACLE_HOME if exist "%ORACLE_HOME%\jdeveloper\ide\extensions\oracle.ide.jar" set "JDEV_HOME=%ORACLE_HOME%\jdeveloper"
if not defined JDEV_HOME if exist "%PROJECT_DIR%\..\ide\extensions\oracle.ide.jar" for %%I in ("%PROJECT_DIR%\..") do set "JDEV_HOME=%%~fI"
if not defined JDEV_HOME if exist "%PROJECT_DIR%\..\..\ide\extensions\oracle.ide.jar" for %%I in ("%PROJECT_DIR%\..\..") do set "JDEV_HOME=%%~fI"
if not defined JDEV_HOME goto :nojdev
for %%I in ("%JDEV_HOME%") do set "JDEV_HOME=%%~fI"
if not exist "%JDEV_HOME%\ide\extensions\oracle.ide.jar" goto :nojdev

for %%I in ("%JDEV_HOME%\..") do set "ORACLE_HOME=%%~fI"
if not defined JDK8_HOME set "JDK8_HOME=%JAVA_HOME%"
if not defined JDK8_HOME for %%I in (javac.exe) do set "JAVAC_ON_PATH=%%~$PATH:I"
if not defined JDK8_HOME if defined JAVAC_ON_PATH for %%I in ("%JAVAC_ON_PATH%") do set "JDK8_HOME=%%~dpI.."
if not defined JDK8_HOME goto :nojdk
for %%I in ("%JDK8_HOME%") do set "JDK8_HOME=%%~fI"
if not exist "%JDK8_HOME%\bin\javac.exe" goto :nojdk
if not exist "%JDK8_HOME%\bin\jar.exe" goto :nojdk

set "CP=%JDEV_HOME%\ide\extensions\oracle.ide.jar"
set "CP=%CP%;%JDEV_HOME%\ide\lib\javatools.jar"
set "CP=%CP%;%JDEV_HOME%\ide\lib\javax-ide.jar"
set "CP=%CP%;%ORACLE_HOME%\oracle_common\modules\oracle.javatools\javatools-nodeps.jar"
set "CP=%CP%;%JDEV_HOME%\modules\oracle.javatools\javatools-exports.jar"
set "CP=%CP%;%JDEV_HOME%\jdev\extensions\oracle.jdeveloper.build.jar"
set "CP=%CP%;%JDEV_HOME%\jdev\extensions\oracle.jdeveloper.java.core.jar"
set "CP=%CP%;%JDEV_HOME%\jdev\extensions\oracle.jdeveloper.common.jar"
set "CP=%CP%;%JDEV_HOME%\jdev\extensions\oracle.ide.library.jar"
for %%F in ("%CP:;=" "%") do if not exist "%%~F" (
  echo Missing required JDeveloper JAR "%%~F" 1>&2
  exit /b 2
)

set "WORK_DIR=%PROJECT_DIR%\build\jdevmate-%RANDOM%-%RANDOM%"
set "BUILD_DIR=%WORK_DIR%\classes"
if not defined JDEVMATE_OUTPUT_DIR set "JDEVMATE_OUTPUT_DIR=%PROJECT_DIR%\dist"
for %%I in ("%JDEVMATE_OUTPUT_DIR%") do set "OUTPUT_JAR=%%~fI\JDevMate.jdev.jar"
set "SOURCES=%WORK_DIR%\sources.args"
mkdir "%BUILD_DIR%"
if errorlevel 1 exit /b 1
"%JDK8_HOME%\bin\javac.exe" -version > "%WORK_DIR%\version.txt" 2>&1
if errorlevel 1 goto :wrongjdk
findstr /B /L /C:"javac 1.8." "%WORK_DIR%\version.txt" >nul
if errorlevel 1 goto :wrongjdk
if not exist "%JDEVMATE_OUTPUT_DIR%" mkdir "%JDEVMATE_OUTPUT_DIR%"
if errorlevel 1 goto :buildfailed

rem javac 8 interprets backslashes inside quoted argfile entries as escapes.
rem Relative paths also keep non-ASCII checkout names outside the argfile.
pushd "%PROJECT_DIR%"
if errorlevel 1 goto :buildfailed
(for %%F in (src\llmagent\*.java) do @echo "src/llmagent/%%~nxF") > "%SOURCES%"
"%JDK8_HOME%\bin\javac.exe" -source 8 -target 8 -encoding UTF-8 -Xlint:all -cp "%CP%" -d "%BUILD_DIR%" @"%SOURCES%"
set "JAVAC_RESULT=%ERRORLEVEL%"
popd
if not "%JAVAC_RESULT%"=="0" goto :buildfailed
"%JDK8_HOME%\bin\jar.exe" cfm "%WORK_DIR%\bundle.jar" "%PROJECT_DIR%\META-INF\MANIFEST.MF" -C "%BUILD_DIR%" . -C "%PROJECT_DIR%" META-INF/extension.xml
if errorlevel 1 goto :buildfailed
move /Y "%WORK_DIR%\bundle.jar" "%OUTPUT_JAR%" >nul
if errorlevel 1 goto :buildfailed
rmdir /s /q "%WORK_DIR%"
echo Build complete: "%OUTPUT_JAR%"
exit /b 0

:nojdev
echo JDeveloper was not found. Set JDEV_HOME to its jdeveloper directory.
echo Example: set "JDEV_HOME=C:\Oracle\Middleware\Oracle_Home\jdeveloper"
exit /b 2

:nojdk
echo JDK 8 was not found. Set JDK8_HOME or JAVA_HOME to a JDK 8 installation.
echo Example: set "JDK8_HOME=C:\Program Files\Java\jdk1.8.0_421"
exit /b 2

:wrongjdk
echo JDK 8 is required. Check JDK8_HOME "%JDK8_HOME%". 1>&2
type "%WORK_DIR%\version.txt" 1>&2
rmdir /s /q "%WORK_DIR%"
exit /b 2

:buildfailed
rmdir /s /q "%WORK_DIR%"
echo JDevMate build failed. 1>&2
exit /b 1

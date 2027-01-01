@echo off
setlocal EnableExtensions DisableDelayedExpansion
rem Holmes BOOT1. Double-click beside Holmes.jar, or drop another .jar here.
rem Use only with a trusted Holmes package. No registry or PATH changes.
set "ERRORLEVEL="
set "APP=%~dp0Holmes.jar"
set "FOLDER=%~dp0"
set "EXT=.jar"
if not "%~1"=="" (
    set "APP=%~f1"
    set "FOLDER=%~dp1"
    set "EXT=%~x1"
)

set "REPORT="
call :openReport 2>nul
if not defined REPORT (
    echo Cannot write Holmes-Diagnose.log beside the JAR, in TEMP or in LOCALAPPDATA.
    set "RESULT=3"
    goto done
)
echo Diagnostic report: "%REPORT%"
echo Before sharing, check the report for personal paths and Java options.
echo Checking Java and .jar associations ...
call :environment >>"%REPORT%" 2>&1
if /i not "%EXT%"==".jar" goto missing
if not exist "%APP%" goto missing
if exist "%APP%\" goto missing
if not defined RUNTIME goto noJava
echo Java: "%RUNTIME%"
>>"%REPORT%" echo Java version probe:
"%RUNTIME%" -version >>"%REPORT%" 2>&1
set "RESULT=%ERRORLEVEL%"
>>"%REPORT%" echo Version probe exit code: %RESULT%
if not "%RESULT%"=="0" (
    echo Java could not start. Check the report for the first error.
    goto done
)
pushd "%FOLDER%" 2>>"%REPORT%"
if errorlevel 1 (
    echo Cannot enter the JAR directory.
    set "RESULT=4"
    goto done
)
echo Starting Holmes. Leave this console open until Holmes closes.
>>"%REPORT%" echo Working directory: "%CD%"
>>"%REPORT%" echo Running "%RUNTIME%" -jar "%APP%"
"%RUNTIME%" -jar "%APP%" >>"%REPORT%" 2>&1
set "RESULT=%ERRORLEVEL%"
popd
>>"%REPORT%" echo Java process exit code: %RESULT%
echo Java process exit code: %RESULT%
goto done

:missing
echo Missing or invalid JAR: "%APP%"
>>"%REPORT%" echo Missing or invalid JAR: "%APP%"
echo Place this script beside Holmes.jar or drag the Holmes JAR onto it.
set "RESULT=2"
goto done

:noJava
echo No usable java.exe in PATH or JAVA_HOME. See the report.
>>"%REPORT%" echo No usable java.exe in PATH or JAVA_HOME.
set "RESULT=5"

:done
if defined REPORT (
    >>"%REPORT%" echo Finished: %DATE% %TIME%  Exit code: %RESULT%
    echo Report: "%REPORT%"
)
if not "%HOLMES_DIAG_NO_PAUSE%"=="1" pause
exit /b %RESULT%

:openReport
rem Only the most recent diagnostic run is kept. Leave Holmes-startup.log alone.
>"%FOLDER%Holmes-Diagnose.log" echo Holmes diagnosis %DATE% %TIME% && set "REPORT=%FOLDER%Holmes-Diagnose.log"
if defined REPORT exit /b
if defined TEMP (
    >"%TEMP%\Holmes-Diagnose.log" echo Holmes diagnosis %DATE% %TIME% && set "REPORT=%TEMP%\Holmes-Diagnose.log"
)
if defined REPORT exit /b
if defined LOCALAPPDATA (
    >"%LOCALAPPDATA%\Holmes-Diagnose.log" echo Holmes diagnosis %DATE% %TIME% && set "REPORT=%LOCALAPPDATA%\Holmes-Diagnose.log"
)
exit /b

:environment
ver
echo JAR: "%APP%"
echo Initial directory: "%CD%"
echo Architecture: %PROCESSOR_ARCHITECTURE% %PROCESSOR_ARCHITEW6432%
echo.
echo --- JAR associations, read only ---
assoc .jar
for /f "tokens=2 delims==" %%F in ('assoc .jar 2^>nul') do ftype "%%F"
echo Explorer UserChoice, if present, can override the default above.
"%SystemRoot%\System32\reg.exe" query "HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\.jar\UserChoice" /v ProgId 2>nul
if errorlevel 1 echo UserChoice not set or unavailable.
echo.
echo --- Java on PATH, in lookup order ---
"%SystemRoot%\System32\where.exe" "$PATH:java.exe"
"%SystemRoot%\System32\where.exe" "$PATH:javaw.exe"
rem PATH-only search prevents an implicit current-directory java.exe launch.
set "RUNTIME="
for %%J in (java.exe) do set "RUNTIME=%%~$PATH:J"
set "HOMEJAVA="
if defined JAVA_HOME set "HOMEJAVA=%JAVA_HOME:"=%\bin\java.exe"
if defined HOMEJAVA for %%J in ("%HOMEJAVA%") do set "HOMEJAVA=%%~fJ"
if not defined HOMEJAVA echo JAVA_HOME is not set.
if defined HOMEJAVA echo JAVA_HOME candidate: "%HOMEJAVA%"
if defined HOMEJAVA if not exist "%HOMEJAVA%" (
    echo JAVA_HOME does not point to an existing java.exe.
    set "HOMEJAVA="
)
if defined RUNTIME if defined HOMEJAVA if /i not "%RUNTIME%"=="%HOMEJAVA%" echo PATH and JAVA_HOME point to different paths. PATH takes priority.
if /i "%RUNTIME%"=="%CommonProgramFiles%\Oracle\Java\javapath\java.exe" call :resolveOracle
if /i "%RUNTIME%"=="%~dp0java.exe" set "RUNTIME="
if /i "%RUNTIME%"=="%FOLDER%java.exe" set "RUNTIME="
if not defined RUNTIME if defined HOMEJAVA set "RUNTIME=%HOMEJAVA%"
if /i "%RUNTIME%"=="%~dp0java.exe" set "RUNTIME="
if /i "%RUNTIME%"=="%FOLDER%java.exe" set "RUNTIME="
if defined RUNTIME echo Selected java.exe: "%RUNTIME%"
exit /b 0

:resolveOracle
rem Only for Oracle's standard PATH shim. Do not run it if a direct JDK is known.
echo Oracle PATH shim: "%RUNTIME%"
set "V="
set "DIRECT="
for /f "tokens=2,*" %%A in ('""%SystemRoot%\System32\reg.exe" query "HKLM\SOFTWARE\JavaSoft\JDK" /v CurrentVersion 2>nul"') do if "%%A"=="REG_SZ" set "V=%%B"
if not defined V exit /b 0
for /f "tokens=2,*" %%A in ('""%SystemRoot%\System32\reg.exe" query "HKLM\SOFTWARE\JavaSoft\JDK\%V%" /v JavaHome 2>nul"') do if "%%A"=="REG_SZ" set "DIRECT=%%B\bin\java.exe"
if not defined DIRECT exit /b 0
if not exist "%DIRECT%" exit /b 0
echo Using direct Oracle JDK %V% from HKLM instead of the PATH shim.
set "RUNTIME=%DIRECT%"
exit /b 0

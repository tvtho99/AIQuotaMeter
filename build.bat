@echo off
setlocal EnableExtensions EnableDelayedExpansion

title QuotaMeter - APK Builder

set "SCRIPT_DIR=%~dp0"
if "%SCRIPT_DIR:~-1%"=="\" set "PROJECT_ROOT=%SCRIPT_DIR:~0,-1%"
if not defined PROJECT_ROOT set "PROJECT_ROOT=%SCRIPT_DIR%"

set "INTERACTIVE=0"
set "VARIANT="
set "DO_CLEAN=0"
set "EXIT_CODE=1"

pushd "%PROJECT_ROOT%" >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Failed to access project directory: "%PROJECT_ROOT%"
    goto :fail
)

if not exist "%PROJECT_ROOT%\gradlew.bat" (
    echo [ERROR] gradlew.bat not found in "%PROJECT_ROOT%"
    goto :fail
)

if "%~1"=="" (
    set "INTERACTIVE=1"
    goto :menu
)

:parse_args
if "%~1"=="" goto :args_done
if /i "%~1"=="debug" (
    set "VARIANT=debug"
) else if /i "%~1"=="1" (
    set "VARIANT=debug"
) else if /i "%~1"=="release" (
    set "VARIANT=release"
) else if /i "%~1"=="2" (
    set "VARIANT=release"
) else if /i "%~1"=="clean" (
    set "DO_CLEAN=1"
) else if /i "%~1"=="--clean" (
    set "DO_CLEAN=1"
) else if /i "%~1"=="-c" (
    set "DO_CLEAN=1"
) else if /i "%~1"=="help" (
    goto :usage
) else if /i "%~1"=="--help" (
    goto :usage
) else if /i "%~1"=="-h" (
    goto :usage
) else if "%~1"=="/?" (
    goto :usage
) else (
    echo [ERROR] Unknown argument: %~1
    echo.
    goto :usage_error
)
shift
goto :parse_args

:args_done
if not defined VARIANT set "VARIANT=debug"
goto :prepare_build

:menu
echo.
echo ============================================================
echo   QuotaMeter - Quick APK Builder
echo ============================================================
echo   [1] Debug APK           (fast, incremental)
echo   [2] Release APK         (signed, minified)
echo   [3] Debug APK (clean)   (clean + rebuild)
echo   [4] Release APK (clean) (clean + rebuild)
echo   [Q] Quit
echo ============================================================
set "CHOICE=1"
set /p "CHOICE=Select build option [1-4, Q] (default 1): "
if defined CHOICE set "CHOICE=!CHOICE:"=!"
if defined CHOICE set "CHOICE=!CHOICE: =!"
if not defined CHOICE set "CHOICE=1"

if "!CHOICE!"=="1" (
    set "VARIANT=debug"
    set "DO_CLEAN=0"
    goto :prepare_build
)
if "!CHOICE!"=="2" (
    set "VARIANT=release"
    set "DO_CLEAN=0"
    goto :prepare_build
)
if "!CHOICE!"=="3" (
    set "VARIANT=debug"
    set "DO_CLEAN=1"
    goto :prepare_build
)
if "!CHOICE!"=="4" (
    set "VARIANT=release"
    set "DO_CLEAN=1"
    goto :prepare_build
)
if /i "!CHOICE!"=="q" (
    set "INTERACTIVE=0"
    set "EXIT_CODE=0"
    goto :done
)

echo.
echo [WARN] Invalid selection: "!CHOICE!". Please enter 1, 2, 3, 4, or Q.
goto :menu

:prepare_build
if /i "%VARIANT%"=="debug" (
    set "GRADLE_TASK=assembleDebug"
    set "BUILD_LABEL=Debug"
) else (
    set "GRADLE_TASK=assembleRelease"
    set "BUILD_LABEL=Release"
)

set "GRADLE_TASKS=%GRADLE_TASK%"
if "%DO_CLEAN%"=="1" set "GRADLE_TASKS=clean %GRADLE_TASK%"
if "%DO_CLEAN%"=="1" set "BUILD_LABEL=%BUILD_LABEL% + clean"

call :detect_java
if errorlevel 1 goto :fail

call :detect_android_sdk
if errorlevel 1 goto :fail

if /i "%VARIANT%"=="release" call :check_release_signing

echo.
echo ============================================================
echo   Building QuotaMeter - %BUILD_LABEL%
echo ============================================================
echo   Command : gradlew.bat %GRADLE_TASKS%
if defined ANDROID_HOME echo   SDK     : %ANDROID_HOME%
echo.

call :now_seconds START_SEC

call "%PROJECT_ROOT%\gradlew.bat" %GRADLE_TASKS%
set "EXIT_CODE=%ERRORLEVEL%"
if not "%EXIT_CODE%"=="0" goto :build_failed

call :now_seconds END_SEC
call :format_elapsed %START_SEC% %END_SEC% ELAPSED_TEXT

set "APK_DIR=%PROJECT_ROOT%\app\build\outputs\apk\%VARIANT%"
set "APK_PATH="
set "APK_SIZE="
set "APK_TIME="

if exist "%APK_DIR%" (
    for /f "delims=" %%F in ('dir /b /a-d /o-d "%APK_DIR%\*.apk" 2^>nul') do (
        if not defined APK_PATH (
            for %%A in ("%APK_DIR%\%%F") do (
                set "APK_PATH=%%~fA"
                set "APK_SIZE=%%~zA"
                set "APK_TIME=%%~tA"
            )
        )
    )
)

if not defined APK_PATH (
    echo.
    echo [ERROR] Gradle succeeded, but no .apk file was found in:
    echo         "%APK_DIR%"
    set "EXIT_CODE=1"
    goto :fail
)

call :format_size %APK_SIZE% APK_SIZE_TEXT

echo.
echo ============================================================
echo   BUILD SUCCEEDED - QuotaMeter (%BUILD_LABEL%) [%ELAPSED_TEXT%]
echo ============================================================
echo   APK Path : %APK_PATH%
echo   Folder   : %APK_DIR%
echo   Size     : %APK_SIZE_TEXT%
echo   Updated  : %APK_TIME%
echo ------------------------------------------------------------
echo   Install via ADB:
echo   adb install -r "%APK_PATH%"
echo ============================================================

echo "%APK_PATH%" | find /i "unsigned" >nul 2>&1
if not errorlevel 1 (
    echo.
    echo [NOTE] Output APK is UNSIGNED and cannot be installed directly on Android
    echo        until signed with a release keystore.
)

set "EXIT_CODE=0"
goto :done

:build_failed
echo.
echo ============================================================
echo   BUILD FAILED (exit code: %EXIT_CODE%)
echo ============================================================
goto :fail

:detect_java
if defined JAVA_HOME (
    if exist "%JAVA_HOME%\bin\java.exe" exit /b 0
)
where java >nul 2>&1
if not errorlevel 1 exit /b 0
if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" (
    set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
    echo [INFO] Auto-detected JAVA_HOME: !JAVA_HOME!
    exit /b 0
)
echo [ERROR] Java not found. Install JDK 17+ or set JAVA_HOME.
exit /b 1

:detect_android_sdk
if exist "%PROJECT_ROOT%\local.properties" (
    findstr /r /c:"^[ 	]*sdk\.dir=" "%PROJECT_ROOT%\local.properties" >nul 2>&1
    if not errorlevel 1 exit /b 0
)
if defined ANDROID_HOME (
    if not defined ANDROID_SDK_ROOT set "ANDROID_SDK_ROOT=%ANDROID_HOME%"
    exit /b 0
)
if defined ANDROID_SDK_ROOT (
    set "ANDROID_HOME=%ANDROID_SDK_ROOT%"
    exit /b 0
)
if exist "%LOCALAPPDATA%\Android\Sdk" (
    set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
    set "ANDROID_SDK_ROOT=%LOCALAPPDATA%\Android\Sdk"
    echo [INFO] Auto-detected Android SDK: !ANDROID_HOME!
    exit /b 0
)
if exist "%USERPROFILE%\AppData\Local\Android\Sdk" (
    set "ANDROID_HOME=%USERPROFILE%\AppData\Local\Android\Sdk"
    set "ANDROID_SDK_ROOT=%USERPROFILE%\AppData\Local\Android\Sdk"
    echo [INFO] Auto-detected Android SDK: !ANDROID_HOME!
    exit /b 0
)
echo [ERROR] Android SDK not found.
echo         Set ANDROID_HOME or create local.properties with sdk.dir=...
exit /b 1

:check_release_signing
set "HAS_ENV_SIGNING=1"
if not defined RELEASE_KEYSTORE_PATH set "HAS_ENV_SIGNING=0"
if not defined RELEASE_STORE_PASSWORD set "HAS_ENV_SIGNING=0"
if not defined RELEASE_KEY_ALIAS set "HAS_ENV_SIGNING=0"
if not defined RELEASE_KEY_PASSWORD set "HAS_ENV_SIGNING=0"
if "%HAS_ENV_SIGNING%"=="1" exit /b 0

set "KEYSTORE_PROPS=%USERPROFILE%\.android\quotameter-release-keystore.properties"
if exist "%KEYSTORE_PROPS%" exit /b 0

echo.
echo [WARN] Release signing config not found:
echo        - %KEYSTORE_PROPS%
echo        - or RELEASE_KEYSTORE_PATH / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD
echo        Gradle may produce an unsigned APK (app-release-unsigned.apk).
exit /b 0

:now_seconds
set "RAW_TIME=%TIME: =0%"
for /f "tokens=1-3 delims=:., " %%a in ("%RAW_TIME%") do (
    set /a "%~1=(1%%a-100)*3600 + (1%%b-100)*60 + (1%%c-100)"
)
exit /b 0

:format_elapsed
set /a "DIFF=%~2 - %~1"
if %DIFF% lss 0 set /a "DIFF+=86400"
if %DIFF% lss 60 (
    set "%~3=%DIFF%s"
    exit /b 0
)
set /a "MINS=DIFF / 60"
set /a "SECS=DIFF %% 60"
set "%~3=%MINS%m %SECS%s"
exit /b 0

:format_size
set "BYTES=%~1"
if not defined BYTES (
    set "%~2=unknown"
    exit /b 0
)
if %BYTES% geq 1048576 goto :format_size_mb
if %BYTES% geq 1024 goto :format_size_kb
set "%~2=%BYTES% bytes"
exit /b 0

:format_size_mb
set /a "MB_INT=BYTES / 1048576"
set /a "MB_DEC=(BYTES %% 1048576) * 100 / 1048576"
if %MB_DEC% lss 10 set "MB_DEC=0%MB_DEC%"
set "%~2=%MB_INT%.%MB_DEC% MB (%BYTES% bytes)"
exit /b 0

:format_size_kb
set /a "KB_INT=BYTES / 1024"
set "%~2=%KB_INT% KB (%BYTES% bytes)"
exit /b 0

:usage
echo Usage: build.bat [debug^|release] [clean]
echo.
echo   (no arguments)  Open interactive menu to choose Debug or Release
echo   debug           Build Debug APK (assembleDebug)
echo   release         Build Release APK (assembleRelease)
echo   clean           Run Gradle clean before assembling
echo.
set "EXIT_CODE=0"
goto :done

:usage_error
echo Usage: build.bat [debug^|release] [clean]
set "EXIT_CODE=1"
goto :fail

:done
popd >nul 2>&1
if "%INTERACTIVE%"=="1" (
    echo.
    pause
)
endlocal & exit /b %EXIT_CODE%

:fail
popd >nul 2>&1
if "%INTERACTIVE%"=="1" (
    echo.
    pause
)
endlocal & exit /b %EXIT_CODE%

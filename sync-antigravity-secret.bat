@echo off
setlocal EnableExtensions DisableDelayedExpansion

set "PROJECT_ROOT=%~dp0"
if "%PROJECT_ROOT:~-1%"=="\" set "PROJECT_ROOT=%PROJECT_ROOT:~0,-1%"
set "SELF_PATH=%~f0"
set "NO_PAUSE=0"
if /i "%~1"=="--no-pause" set "NO_PAUSE=1"

powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$s = [IO.File]::ReadAllText($env:SELF_PATH, [Text.Encoding]::UTF8); $p = ($s -split '#__PS_BEGIN__\r?\n', 2)[1]; & ([scriptblock]::Create($p))"
set "EXIT_CODE=%ERRORLEVEL%"

if "%NO_PAUSE%"=="0" (
    echo %cmdcmdline% | findstr /i /c:"/c" >nul 2>&1
    if not errorlevel 1 (
        echo.
        pause
    )
)
endlocal & exit /b %EXIT_CODE%

#__PS_BEGIN__
$ErrorActionPreference = 'Stop'

$projectRoot = $env:PROJECT_ROOT
$localPropsFile = Join-Path $projectRoot 'local.properties'
$appContainerFile = Join-Path $projectRoot 'app\src\main\java\com\kmnexus\quotameter\app\AppContainer.kt'

$expectedClientId = '1071006060591-tmhssin2h21lcre235vtolojh4g403ep.apps.googleusercontent.com'
if (Test-Path -LiteralPath $appContainerFile) {
    $containerText = [IO.File]::ReadAllText($appContainerFile, [Text.Encoding]::UTF8)
    $idMatch = [regex]::Match(
        $containerText,
        'antigravityTokenClient\s*=\s*OAuthTokenClient\([\s\S]*?clientId\s*=\s*"([0-9]+-[A-Za-z0-9_-]+\.apps\.googleusercontent\.com)"'
    )
    if ($idMatch.Success) {
        $expectedClientId = $idMatch.Groups[1].Value
    }
}

$candidateRoots = New-Object System.Collections.Generic.List[string]
foreach ($base in @(
    "$env:LOCALAPPDATA\Programs\Antigravity IDE",
    "$env:LOCALAPPDATA\Programs\antigravity",
    "$env:LOCALAPPDATA\Programs\Antigravity",
    "$env:ProgramFiles\Antigravity IDE",
    "$env:ProgramFiles\antigravity",
    "$env:ProgramFiles\Antigravity",
    "${env:ProgramFiles(x86)}\Antigravity IDE",
    "${env:ProgramFiles(x86)}\antigravity"
)) {
    if ($base -and (Test-Path -LiteralPath $base)) {
        $candidateRoots.Add($base)
    }
}

foreach ($cmdName in @('antigravity', 'agy')) {
    $cmd = Get-Command $cmdName -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd -and $cmd.Source) {
        $dir = Split-Path -Parent $cmd.Source
        for ($i = 0; $i -lt 3 -and $dir; $i++) {
            if (Test-Path -LiteralPath $dir) {
                $candidateRoots.Add($dir)
            }
            $dir = Split-Path -Parent $dir
        }
    }
}

$uniqueRoots = $candidateRoots | Where-Object { $_ } | Select-Object -Unique

if (-not $uniqueRoots) {
    Write-Host '[WARN] Antigravity installation folder not found on this machine.'
    exit 1
}

$fastRelativePaths = @(
    'resources\app\out\main.js'
)
$binaryRelativePaths = @(
    'resources\bin\language_server.exe',
    'resources\app\extensions\antigravity\bin\language_server.exe',
    'resources\app\extensions\antigravity\bin\language_server_windows_x64.exe'
)

$pairPattern = '([0-9]+-[A-Za-z0-9_-]+\.apps\.googleusercontent\.com).{0,60}?(GOCSPX-[A-Za-z0-9_-]{20,})'
$latin1 = [Text.Encoding]::GetEncoding('ISO-8859-1')

function Find-AntigravityOAuthPair {
    param(
        [string[]]$Roots,
        [string[]]$RelativePaths,
        [string]$TargetClientId
    )
    $fallbackMatch = $null
    foreach ($root in $Roots) {
        foreach ($rel in $RelativePaths) {
            $fullPath = Join-Path $root $rel
            if (-not (Test-Path -LiteralPath $fullPath)) { continue }
            $content = [IO.File]::ReadAllText($fullPath, $latin1)
            $matches = [regex]::Matches($content, $pairPattern)
            foreach ($m in $matches) {
                $cid = $m.Groups[1].Value
                $csec = $m.Groups[2].Value
                if ($cid -eq $TargetClientId) {
                    return [pscustomobject]@{
                        ClientId = $cid
                        ClientSecret = $csec
                        File = $fullPath
                        ClientIdChanged = $false
                    }
                }
            }
            if (-not $fallbackMatch -and $matches.Count -gt 0) {
                $markerIdx = $content.IndexOf('vs/platform/cloudCode/common/oauthClient.js', [StringComparison]::Ordinal)
                $slice = if ($markerIdx -ge 0) {
                    $len = [Math]::Min(4000, $content.Length - $markerIdx)
                    $content.Substring($markerIdx, $len)
                } else {
                    $content
                }
                $first = [regex]::Match($slice, $pairPattern)
                if ($first.Success) {
                    $fallbackMatch = [pscustomobject]@{
                        ClientId = $first.Groups[1].Value
                        ClientSecret = $first.Groups[2].Value
                        File = $fullPath
                        ClientIdChanged = $true
                    }
                }
            }
        }
    }
    return $fallbackMatch
}

$found = Find-AntigravityOAuthPair -Roots $uniqueRoots -RelativePaths $fastRelativePaths -TargetClientId $expectedClientId
if (-not $found) {
    Write-Host '[INFO] Not found in out\main.js, scanning Antigravity language_server binaries...'
    $found = Find-AntigravityOAuthPair -Roots $uniqueRoots -RelativePaths $binaryRelativePaths -TargetClientId $expectedClientId
}

if (-not $found) {
    Write-Host '[ERROR] Could not find Antigravity OAuth client_secret in installed files.'
    exit 1
}

Write-Host "[INFO] Found ClientId     : $($found.ClientId)"
Write-Host "[INFO] Found ClientSecret : $($found.ClientSecret)"
Write-Host "[INFO] Source file        : $($found.File)"

if ($found.ClientIdChanged) {
    Write-Host "[WARN] Detected ClientId differs from AppContainer.kt ($expectedClientId)."
    Write-Host '[WARN] Check AppContainer.kt and QuotaMeterNavHost.kt if Antigravity rotated clientId too.'
}

$propsText = if (Test-Path -LiteralPath $localPropsFile) {
    [IO.File]::ReadAllText($localPropsFile, [Text.Encoding]::UTF8)
} else {
    ''
}
$propPattern = '(?m)^[ \t]*antigravity\.oauth\.clientSecret[ \t]*=[ \t]*(.*)$'
$propMatch = [regex]::Match($propsText, $propPattern)

if ($propMatch.Success -and $propMatch.Groups[1].Value.Trim() -eq $found.ClientSecret) {
    Write-Host '[OK] antigravity.oauth.clientSecret in local.properties is already up to date.'
    exit 0
}

$newLine = "antigravity.oauth.clientSecret=$($found.ClientSecret)"
if ($propMatch.Success) {
    $updatedText = [regex]::Replace(
        $propsText,
        $propPattern,
        { param($m) $newLine },
        1
    )
} elseif ([string]::IsNullOrEmpty($propsText)) {
    $updatedText = $newLine + "`n"
} elseif ($propsText.EndsWith("`n")) {
    $updatedText = $propsText + $newLine + "`n"
} else {
    $updatedText = $propsText + "`n" + $newLine + "`n"
}

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[IO.File]::WriteAllText($localPropsFile, $updatedText, $utf8NoBom)

Write-Host '[UPDATED] local.properties with antigravity.oauth.clientSecret (gitignored).'
exit 0

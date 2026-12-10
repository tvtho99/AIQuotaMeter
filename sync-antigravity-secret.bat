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

$uniqueRootsList = New-Object System.Collections.Generic.List[string]
$seenRoots = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::OrdinalIgnoreCase)
foreach ($r in $candidateRoots) {
    if (-not $r) { continue }
    $normalizedRoot = [IO.Path]::GetFullPath($r).TrimEnd('\', '/')
    if ($seenRoots.Add($normalizedRoot)) {
        $uniqueRootsList.Add($normalizedRoot)
    }
}
$uniqueRoots = $uniqueRootsList.ToArray()

if ($uniqueRoots.Count -eq 0) {
    Write-Host '[WARN] Antigravity installation folder not found on this machine.'
    exit 1
}

$fastRelativePaths = @(
    'resources\app\out\main.js',
    'resources\app.asar'
)
$binaryRelativePaths = @(
    'resources\bin\language_server.exe',
    'resources\bin\language_server_windows_x64.exe',
    'resources\app\extensions\antigravity\bin\language_server.exe',
    'resources\app\extensions\antigravity\bin\language_server_windows_x64.exe',
    'resources\app\extensions\antigravity\bin\language_server_windows_arm64.exe'
)

$clientIdRegexText = '(?<![A-Za-z0-9_-])[0-9]+-[A-Za-z0-9_-]+\.apps\.googleusercontent\.com(?![A-Za-z0-9._-])'
$clientSecretRegexText = '(?<![A-Za-z0-9_-])GOCSPX-[A-Za-z0-9_-]{28}(?![A-Za-z0-9_-])'
# Go .rdata packs string literals back-to-back without NUL separators on either side
# (e.g. "generateContentGOCSPX-...cloudcode-pa" or "it1071006060591-...comactuatorserver"),
# so binary scans cannot require non-word boundaries around matches.
$binaryClientIdRegexText = '[0-9]+-[A-Za-z0-9_-]+\.apps\.googleusercontent\.com'
$binaryClientSecretRegexText = 'GOCSPX-[A-Za-z0-9_-]{28}'
$pairPattern = "($clientIdRegexText)[\s\S]{0,160}?($clientSecretRegexText)|($clientSecretRegexText)[\s\S]{0,160}?($clientIdRegexText)"
$latin1 = [Text.Encoding]::GetEncoding('ISO-8859-1')

if (-not ('QuotaMeter.PeOAuthScanner' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;

namespace QuotaMeter {
    public static class PeOAuthScanner {
        public static List<Tuple<int, long>> FindRefs(
            byte[] bytes,
            int textRAddr,
            int textRSize,
            uint textVAddr,
            long[] targetRvas,
            long[] dataRanges,
            ulong imageBase,
            ulong[] targetVas
        ) {
            var hits = new List<Tuple<int, long>>();
            if (textRSize >= 7 && targetRvas.Length > 0) {
                long minRva = long.MaxValue;
                long maxRva = long.MinValue;
                for (int i = 0; i < targetRvas.Length; i++) {
                    if (targetRvas[i] < minRva) minRva = targetRvas[i];
                    if (targetRvas[i] > maxRva) maxRva = targetRvas[i];
                }
                int textEnd = Math.Min(bytes.Length, textRAddr + textRSize) - 7;
                for (int p = textRAddr; p <= textEnd; p++) {
                    byte b0 = bytes[p];
                    if ((b0 == 0x48 || b0 == 0x4C) && bytes[p + 1] == 0x8D && (bytes[p + 2] & 0xC7) == 0x05) {
                        int disp = BitConverter.ToInt32(bytes, p + 3);
                        long nextRva = (long)textVAddr + (p + 7 - textRAddr);
                        long target = nextRva + disp;
                        if (target >= minRva && target <= maxRva) {
                            for (int i = 0; i < targetRvas.Length; i++) {
                                if (target == targetRvas[i]) {
                                    hits.Add(Tuple.Create(p, target));
                                    break;
                                }
                            }
                        }
                    }
                }
            }
            if (dataRanges.Length >= 2 && targetVas.Length > 0) {
                ulong minVa = ulong.MaxValue;
                ulong maxVa = 0;
                for (int i = 0; i < targetVas.Length; i++) {
                    if (targetVas[i] < minVa) minVa = targetVas[i];
                    if (targetVas[i] > maxVa) maxVa = targetVas[i];
                }
                for (int r = 0; r + 1 < dataRanges.Length; r += 2) {
                    int secStart = (int)dataRanges[r];
                    int secEnd = Math.Min(bytes.Length, secStart + (int)dataRanges[r + 1]) - 8;
                    for (int p = secStart; p <= secEnd; p += 8) {
                        ulong val = BitConverter.ToUInt64(bytes, p);
                        if (val >= minVa && val <= maxVa) {
                            for (int i = 0; i < targetVas.Length; i++) {
                                if (val == targetVas[i]) {
                                    hits.Add(Tuple.Create(p, (long)(val - imageBase)));
                                    break;
                                }
                            }
                        }
                    }
                }
            }
            return hits;
        }
    }
}
'@
}

function Find-RegexHitsByAnchor {
    param(
        [string]$Content,
        [string]$Anchor,
        [string]$Pattern,
        [int]$Before = 128,
        [int]$After = 64
    )
    $hits = New-Object System.Collections.Generic.List[object]
    $seenOffsets = New-Object 'System.Collections.Generic.HashSet[int]'
    $searchAt = 0
    while ($searchAt -lt $Content.Length) {
        $idx = $Content.IndexOf($Anchor, $searchAt, [StringComparison]::Ordinal)
        if ($idx -lt 0) { break }
        $winStart = [Math]::Max(0, $idx - $Before)
        $winEnd = [Math]::Min($Content.Length, $idx + $Anchor.Length + $After)
        $slice = $Content.Substring($winStart, $winEnd - $winStart)
        foreach ($m in [regex]::Matches($slice, $Pattern)) {
            $absOffset = $winStart + $m.Index
            if ($seenOffsets.Add($absOffset)) {
                $hits.Add([pscustomobject]@{
                    Index = $absOffset
                    Value = $m.Value
                })
            }
        }
        $searchAt = $idx + $Anchor.Length
    }
    return ,($hits.ToArray())
}

function Convert-FileOffsetToRva {
    param(
        [int]$FileOffset,
        $Sections
    )
    foreach ($sec in $Sections) {
        if ($FileOffset -ge $sec.RAddr -and $FileOffset -lt ($sec.RAddr + $sec.RSize)) {
            return [int64]($sec.VAddr + ($FileOffset - $sec.RAddr))
        }
    }
    return $null
}

function Find-PeBinaryOAuthPair {
    param(
        [byte[]]$Bytes,
        [string]$FullPath,
        [string]$TargetClientId,
        $CidHits,
        $SecHits
    )
    if ($Bytes.Length -lt 0x40 -or $Bytes[0] -ne 0x4D -or $Bytes[1] -ne 0x5A) {
        return $null
    }
    $peOff = [BitConverter]::ToInt32($Bytes, 0x3C)
    if ($peOff -lt 0 -or ($peOff + 24 + 24 + 8) -gt $Bytes.Length) {
        return $null
    }
    if ($Bytes[$peOff] -ne 0x50 -or $Bytes[$peOff + 1] -ne 0x45 -or $Bytes[$peOff + 2] -ne 0 -or $Bytes[$peOff + 3] -ne 0) {
        return $null
    }
    $optMagic = [BitConverter]::ToUInt16($Bytes, $peOff + 24)
    if ($optMagic -ne 0x020B) {
        return $null
    }

    if (@($CidHits).Count -eq 0 -or @($SecHits).Count -eq 0) {
        return $null
    }

    $distinctIds = $CidHits | ForEach-Object { $_.Value } | Select-Object -Unique
    $distinctSecrets = $SecHits | ForEach-Object { $_.Value } | Select-Object -Unique

    $numSec = [BitConverter]::ToUInt16($Bytes, $peOff + 6)
    $optSize = [BitConverter]::ToUInt16($Bytes, $peOff + 20)
    $imageBase = [BitConverter]::ToUInt64($Bytes, $peOff + 24 + 24)
    $secTable = $peOff + 24 + $optSize
    if (($secTable + $numSec * 40) -gt $Bytes.Length) {
        return $null
    }

    $sections = New-Object System.Collections.Generic.List[object]
    $textSec = $null
    $dataRangesList = New-Object System.Collections.Generic.List[long]
    for ($i = 0; $i -lt $numSec; $i++) {
        $off = $secTable + $i * 40
        $secName = ([Text.Encoding]::ASCII.GetString($Bytes, $off, 8)).TrimEnd([char]0)
        $vAddr = [BitConverter]::ToUInt32($Bytes, $off + 12)
        $rSize = [BitConverter]::ToUInt32($Bytes, $off + 16)
        $rAddr = [BitConverter]::ToUInt32($Bytes, $off + 20)
        $secObj = [pscustomobject]@{
            Name = $secName
            VAddr = $vAddr
            RAddr = $rAddr
            RSize = $rSize
        }
        $sections.Add($secObj)
        if ($secName -eq '.text' -and -not $textSec) {
            $textSec = $secObj
        } elseif ($secName -in @('.rdata', '.data')) {
            $dataRangesList.Add([long]$rAddr)
            $dataRangesList.Add([long]$rSize)
        }
    }

    $cidByRva = @{}
    $secByRva = @{}
    $targetRvasList = New-Object System.Collections.Generic.List[long]
    $targetVasList = New-Object System.Collections.Generic.List[uint64]

    foreach ($m in $CidHits) {
        $rva = Convert-FileOffsetToRva -FileOffset $m.Index -Sections $sections
        if ($null -ne $rva -and -not $cidByRva.ContainsKey($rva)) {
            $cidByRva[$rva] = $m.Value
            $targetRvasList.Add($rva)
            $targetVasList.Add($imageBase + [uint64]$rva)
        }
    }
    foreach ($m in $SecHits) {
        $rva = Convert-FileOffsetToRva -FileOffset $m.Index -Sections $sections
        if ($null -ne $rva -and -not $secByRva.ContainsKey($rva)) {
            $secByRva[$rva] = $m.Value
            $targetRvasList.Add($rva)
            $targetVasList.Add($imageBase + [uint64]$rva)
        }
    }

    if ($targetRvasList.Count -gt 0) {
        $textRAddr = if ($textSec) { [int]$textSec.RAddr } else { 0 }
        $textRSize = if ($textSec) { [int]$textSec.RSize } else { 0 }
        $textVAddr = if ($textSec) { [uint32]$textSec.VAddr } else { [uint32]0 }
        $refs = [QuotaMeter.PeOAuthScanner]::FindRefs(
            $Bytes,
            $textRAddr,
            $textRSize,
            $textVAddr,
            $targetRvasList.ToArray(),
            $dataRangesList.ToArray(),
            $imageBase,
            $targetVasList.ToArray()
        )
        $cidRefs = $refs | Where-Object { $cidByRva.ContainsKey([long]$_.Item2) }
        $secRefs = $refs | Where-Object { $secByRva.ContainsKey([long]$_.Item2) }

        $pairCounts = @{}
        foreach ($cr in $cidRefs) {
            $cidVal = $cidByRva[[long]$cr.Item2]
            $bestSecret = $null
            $bestDist = [int]::MaxValue
            foreach ($sr in $secRefs) {
                $dist = [Math]::Abs($sr.Item1 - $cr.Item1)
                if ($dist -le 256 -and $dist -lt $bestDist) {
                    $bestDist = $dist
                    $bestSecret = $secByRva[[long]$sr.Item2]
                }
            }
            if ($bestSecret) {
                $pairKey = "$cidVal`0$bestSecret"
                if ($pairCounts.ContainsKey($pairKey)) {
                    $pairCounts[$pairKey]++
                } else {
                    $pairCounts[$pairKey] = 1
                }
            }
        }

        if ($pairCounts.Count -gt 0) {
            $ranked = $pairCounts.GetEnumerator() | Sort-Object -Property Value -Descending
            foreach ($entry in $ranked) {
                $parts = $entry.Key -split "`0", 2
                if ($parts[0] -eq $TargetClientId) {
                    return [pscustomobject]@{
                        ClientId = $parts[0]
                        ClientSecret = $parts[1]
                        File = $FullPath
                        ClientIdChanged = $false
                    }
                }
            }
            $topParts = ($ranked | Select-Object -First 1).Key -split "`0", 2
            return [pscustomobject]@{
                ClientId = $topParts[0]
                ClientSecret = $topParts[1]
                File = $FullPath
                ClientIdChanged = ($topParts[0] -ne $TargetClientId)
            }
        }
    }

    if (@($distinctIds).Count -eq 1 -and @($distinctSecrets).Count -eq 1) {
        $onlyCid = @($distinctIds)[0]
        $onlySec = @($distinctSecrets)[0]
        return [pscustomobject]@{
            ClientId = $onlyCid
            ClientSecret = $onlySec
            File = $FullPath
            ClientIdChanged = ($onlyCid -ne $TargetClientId)
        }
    }

    return $null
}

function Find-AntigravityOAuthPair {
    param(
        [string[]]$Roots,
        [string[]]$RelativePaths,
        [string]$TargetClientId,
        [bool]$AllowPeReferenceScan = $false
    )
    $fallbackMatch = $null
    foreach ($root in $Roots) {
        foreach ($rel in $RelativePaths) {
            $fullPath = Join-Path $root $rel
            if (-not (Test-Path -LiteralPath $fullPath)) { continue }
            $bytes = [IO.File]::ReadAllBytes($fullPath)
            $content = $latin1.GetString($bytes)
            if ($content.IndexOf('GOCSPX-', [StringComparison]::Ordinal) -lt 0) { continue }
            if ($content.IndexOf('.apps.googleusercontent.com', [StringComparison]::Ordinal) -lt 0) { continue }

            $secPattern = if ($AllowPeReferenceScan) { $binaryClientSecretRegexText } else { $clientSecretRegexText }
            $secHits = Find-RegexHitsByAnchor -Content $content -Anchor 'GOCSPX-' -Pattern $secPattern -Before 2 -After 40
            if (@($secHits).Count -eq 0) { continue }

            $adjacentPairs = New-Object System.Collections.Generic.List[object]
            foreach ($sh in $secHits) {
                $winStart = [Math]::Max(0, $sh.Index - 280)
                $winEnd = [Math]::Min($content.Length, $sh.Index + 320)
                $slice = $content.Substring($winStart, $winEnd - $winStart)
                foreach ($m in [regex]::Matches($slice, $pairPattern)) {
                    if ($m.Groups[1].Success) {
                        $cid = $m.Groups[1].Value
                        $csec = $m.Groups[2].Value
                    } else {
                        $csec = $m.Groups[3].Value
                        $cid = $m.Groups[4].Value
                    }
                    $pairObj = [pscustomobject]@{
                        Index = $winStart + $m.Index
                        ClientId = $cid
                        ClientSecret = $csec
                    }
                    if ($cid -eq $TargetClientId) {
                        return [pscustomobject]@{
                            ClientId = $cid
                            ClientSecret = $csec
                            File = $fullPath
                            ClientIdChanged = $false
                        }
                    }
                    $adjacentPairs.Add($pairObj)
                }
            }

            if (-not $fallbackMatch -and $adjacentPairs.Count -gt 0) {
                $markerIdx = $content.IndexOf('vs/platform/cloudCode/common/oauthClient.js', [StringComparison]::Ordinal)
                $chosen = $null
                if ($markerIdx -ge 0) {
                    $chosen = $adjacentPairs | Where-Object {
                        $_.Index -ge $markerIdx -and $_.Index -le ($markerIdx + 4000)
                    } | Select-Object -First 1
                }
                if (-not $chosen) {
                    $chosen = $adjacentPairs[0]
                }
                $fallbackMatch = [pscustomobject]@{
                    ClientId = $chosen.ClientId
                    ClientSecret = $chosen.ClientSecret
                    File = $fullPath
                    ClientIdChanged = ($chosen.ClientId -ne $TargetClientId)
                }
            }

            if ($AllowPeReferenceScan) {
                $exactTargetIdx = $content.IndexOf($TargetClientId, [StringComparison]::Ordinal)
                $rawCidHits = Find-RegexHitsByAnchor -Content $content -Anchor '.apps.googleusercontent.com' -Pattern $binaryClientIdRegexText -Before 128 -After 16
                $cidHitsList = New-Object System.Collections.Generic.List[object]
                foreach ($ch in $rawCidHits) {
                    $cidHitsList.Add($ch)
                }
                if ($exactTargetIdx -ge 0 -and -not ($cidHitsList | Where-Object { $_.Value -eq $TargetClientId })) {
                    $cidHitsList.Add([pscustomobject]@{
                        Index = $exactTargetIdx
                        Value = $TargetClientId
                    })
                }
                $peMatch = Find-PeBinaryOAuthPair -Bytes $bytes -FullPath $fullPath -TargetClientId $TargetClientId -CidHits ($cidHitsList.ToArray()) -SecHits $secHits
                if ($peMatch) {
                    if (-not $peMatch.ClientIdChanged) {
                        return $peMatch
                    }
                    if (-not $fallbackMatch) {
                        $fallbackMatch = $peMatch
                    }
                }
            }
        }
    }
    return $fallbackMatch
}

$found = Find-AntigravityOAuthPair -Roots $uniqueRoots -RelativePaths $fastRelativePaths -TargetClientId $expectedClientId
if (-not $found) {
    Write-Host '[INFO] Not found in out\main.js or app.asar, scanning Antigravity language_server binaries...'
    $found = Find-AntigravityOAuthPair -Roots $uniqueRoots -RelativePaths $binaryRelativePaths -TargetClientId $expectedClientId -AllowPeReferenceScan $true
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
$propPattern = '(?m)^[ \t]*antigravity\.oauth\.clientSecret[ \t]*=[ \t]*([^\r\n]*)'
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

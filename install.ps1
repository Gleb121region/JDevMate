param(
    [string]$JdevHome = $env:JDEV_HOME
)

$ErrorActionPreference = 'Stop'
$ProjectDir = $PSScriptRoot
$Language = $env:JDEVMATE_LANGUAGE
if ([string]::IsNullOrWhiteSpace($Language)) {
    $Language = (Get-UICulture).TwoLetterISOLanguageName
}
function Get-JDevMateMessage([string]$Ru, [string]$En) {
    if ($Language -eq 'ru') { return $Ru }
    return $En
}

if ([string]::IsNullOrWhiteSpace($JdevHome)) {
    $Candidates = @()
    if (-not [string]::IsNullOrWhiteSpace($env:ORACLE_HOME)) {
        $Candidates += (Join-Path $env:ORACLE_HOME 'jdeveloper')
    }
    $Candidates += (Join-Path $ProjectDir '..')
    $Candidates += (Join-Path $ProjectDir '..\..')
    foreach ($Candidate in $Candidates) {
        if (Test-Path -LiteralPath (Join-Path $Candidate 'ide\extensions\oracle.ide.jar') -PathType Leaf) {
            $JdevHome = $Candidate
            break
        }
    }
}

if ([string]::IsNullOrWhiteSpace($JdevHome) -or
    -not (Test-Path -LiteralPath (Join-Path $JdevHome 'ide\extensions\oracle.ide.jar') -PathType Leaf)) {
    throw (Get-JDevMateMessage 'Укажите JDEV_HOME — каталог jdeveloper внутри Oracle Home.' 'Set JDEV_HOME to the jdeveloper directory inside Oracle Home.')
}
$JdevHome = (Resolve-Path -LiteralPath $JdevHome).ProviderPath

$OutputDir = $env:JDEVMATE_OUTPUT_DIR
if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    $OutputDir = Join-Path $ProjectDir 'dist'
}
$SourceJar = Join-Path $OutputDir 'JDevMate.jdev.jar'
if (-not (Test-Path -LiteralPath $SourceJar -PathType Leaf) -or (Get-Item -LiteralPath $SourceJar).Length -eq 0) {
    throw (Get-JDevMateMessage "Нет готового JAR $SourceJar. Выполните .\build.cmd." "Missing or empty $SourceJar. Run .\build.cmd first.")
}
$SourceJar = (Resolve-Path -LiteralPath $SourceJar).ProviderPath
foreach ($Name in 'llm-agent.jdev.jar','JDevMate.jdev.jar') {
    $Existing = Join-Path $JdevHome "codecheck\jdev\$Name"
    if (Test-Path -LiteralPath $Existing -PathType Leaf) {
        throw (Get-JDevMateMessage "Перенесите предыдущую копию $Existing из каталога расширений и повторите установку." "Move the existing copy $Existing outside the extension directories and retry.")
    }
}
$DropinsDir = Join-Path $JdevHome 'dropins'
$TargetJar = Join-Path $DropinsDir 'JDevMate.jdev.jar'
$LegacyJar = Join-Path $DropinsDir 'llm-agent.jdev.jar'
if ($SourceJar -eq $TargetJar -or [System.IO.Directory]::Exists($TargetJar)) {
    throw (Get-JDevMateMessage 'Выберите отдельный каталог сборки в JDEVMATE_OUTPUT_DIR.' 'Set JDEVMATE_OUTPUT_DIR to a separate build output directory.')
}
[System.IO.Directory]::CreateDirectory($DropinsDir) | Out-Null
$Stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fffffff'
$TempJar = Join-Path $DropinsDir ([System.IO.Path]::GetRandomFileName())
$LegacyMoved = $false
try {
    [System.IO.File]::Copy($SourceJar, $TempJar)
    if ([System.IO.File]::Exists($LegacyJar)) {
        [System.IO.File]::Move($LegacyJar, "$LegacyJar.bak-$Stamp")
        $LegacyMoved = $true
        Write-Output (Get-JDevMateMessage "Резервная копия — $LegacyJar.bak-$Stamp" "Backup — $LegacyJar.bak-$Stamp")
    }
    if ([System.IO.File]::Exists($TargetJar)) {
        [System.IO.File]::Replace($TempJar, $TargetJar, "$TargetJar.bak-$Stamp")
        Write-Output (Get-JDevMateMessage "Резервная копия — $TargetJar.bak-$Stamp" "Backup — $TargetJar.bak-$Stamp")
    } else {
        [System.IO.File]::Move($TempJar, $TargetJar)
    }
} catch {
    if ($LegacyMoved) {
        [System.IO.File]::Move("$LegacyJar.bak-$Stamp", $LegacyJar)
    }
    throw
} finally {
    [System.IO.File]::Delete($TempJar)
}
Write-Output (Get-JDevMateMessage "JDevMate установлен в $TargetJar. Перезапустите JDeveloper." "Installed JDevMate in $TargetJar. Restart JDeveloper.")

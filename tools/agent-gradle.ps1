# Serializes Gradle invocations between parallel agents working in the same checkout.
# Usage: pwsh -NoProfile -File tools/agent-gradle.ps1 :app:compileDebugKotlin [more gradle args]
param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
$lockPath = Join-Path $repoRoot ".agent-gradle.lock"
$outPath = Join-Path $repoRoot ".agent-gradle.out"

$deadline = (Get-Date).AddMinutes(20)
$stream = $null
while ($null -eq $stream) {
    try {
        $stream = [System.IO.File]::Open(
            $lockPath,
            [System.IO.FileMode]::OpenOrCreate,
            [System.IO.FileAccess]::ReadWrite,
            [System.IO.FileShare]::None
        )
    } catch {
        if ((Get-Date) -gt $deadline) { throw "Timed out waiting for the Gradle lock ($lockPath)" }
        Start-Sleep -Milliseconds 500
    }
}

try {
    Push-Location $repoRoot
    try {
        & (Join-Path $repoRoot "gradlew.bat") @GradleArgs --console=plain 2>&1 |
            Tee-Object -FilePath $outPath
        $exit = $LASTEXITCODE
    } finally {
        Pop-Location
    }
} finally {
    $stream.Close()
    $stream.Dispose()
}

exit $exit

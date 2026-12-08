. "$PSScriptRoot\scripts\Environment.ps1"
Push-Location $PSScriptRoot
try {
    if (-not (Test-Path -LiteralPath 'engine/target/release/duplicados-engine.exe')) { & '.\Compilar.ps1' }
    $env:DUPLICADOS_ENGINE = Join-Path $PSScriptRoot 'engine\target\release\duplicados-engine.exe'
    Invoke-Gradle @('--no-daemon', ':app:run')
} finally { Pop-Location }

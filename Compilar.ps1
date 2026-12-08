param([switch]$Empaquetar)
. "$PSScriptRoot\scripts\Environment.ps1"
if (-not (Get-Command cargo -ErrorAction SilentlyContinue)) {
    throw 'Falta Rust o su enlazador. Instala Rust MSVC con las herramientas C++, o Rust GNU con GCC/MinGW. Consulta README.md.'
}
Push-Location $PSScriptRoot
try {
    Invoke-Checked 'cargo' @('test', '--locked', '--manifest-path', 'engine/Cargo.toml')
    Invoke-Checked 'cargo' @('build', '--locked', '--release', '--manifest-path', 'engine/Cargo.toml')
    New-Item -ItemType Directory -Path 'app/resources/windows' -Force | Out-Null
    Copy-Item -LiteralPath 'engine/target/release/duplicados-engine.exe' -Destination 'app/resources/windows/duplicados-engine.exe' -Force
    Invoke-Gradle @('--no-daemon', ':app:desktopTest', ':app:desktopJar')
    if ($Empaquetar) {
        Invoke-Gradle @('--no-daemon', ':app:createDistributable')
        Write-Host 'Aplicación con runtime: app\build\compose\binaries\main\app\duplicados'
    }
    Write-Host 'Compilación y pruebas terminadas.'
} finally { Pop-Location }

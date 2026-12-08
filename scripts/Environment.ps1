$ErrorActionPreference = 'Stop'
$ProjectRoot = Split-Path -Parent $PSScriptRoot
# Refresh user-installed Rust/GCC paths in shells opened before their installation.
$pathEntries = @(([Environment]::GetEnvironmentVariable('Path','User') -split ';') + ($env:PATH -split ';')) | Where-Object { $_ } | Select-Object -Unique
$env:PATH = $pathEntries -join [IO.Path]::PathSeparator
$DevelopmentProxy = $null
try {
    $systemProxy = [Net.WebRequest]::GetSystemWebProxy()
    $mavenUri = [Uri]'https://repo.maven.apache.org/maven2/'
    $mavenProxy = $systemProxy.GetProxy($mavenUri)
    if ($mavenProxy.Host -ne $mavenUri.Host) { $DevelopmentProxy = $mavenProxy }
    $cratesUri = [Uri]'https://index.crates.io/config.json'
    $cratesProxy = $systemProxy.GetProxy($cratesUri)
    if (-not $env:CARGO_HTTP_PROXY -and $cratesProxy.Host -ne $cratesUri.Host) { $env:CARGO_HTTP_PROXY = $cratesProxy.AbsoluteUri }
} catch { Write-Verbose 'No se encontró proxy de desarrollo; se usa la configuración existente.' }
if (-not $env:JAVA_HOME) {
    $portableJdk = Get-ChildItem -LiteralPath (Join-Path $ProjectRoot '.tools') -Directory -Filter 'jdk-*' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($portableJdk) { $env:JAVA_HOME = $portableJdk.FullName }
}
if ($env:JAVA_HOME) { $env:PATH = (Join-Path $env:JAVA_HOME 'bin') + [IO.Path]::PathSeparator + $env:PATH }
$env:GRADLE_USER_HOME = Join-Path $ProjectRoot '.tools\gradle-cache'
if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    throw 'Falta Java JDK 21. Consulta README.md o ejecuta node scripts/setup-java.mjs y extrae el ZIP en .tools.'
}
if (-not (Get-Command cargo -ErrorAction SilentlyContinue)) {
    $cargoBin = Join-Path $env:USERPROFILE '.cargo\bin'
    if (Test-Path -LiteralPath (Join-Path $cargoBin 'cargo.exe')) { $env:PATH = $cargoBin + [IO.Path]::PathSeparator + $env:PATH }
}

function Invoke-Checked {
    param([string]$Executable, [string[]]$Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Falló $Executable (código $LASTEXITCODE)" }
}

function Invoke-Gradle {
    param([string[]]$Arguments)
    $portable = Join-Path $ProjectRoot '.tools\gradle-8.14.3\bin\gradle.bat'
    $launcher = if (Test-Path -LiteralPath $portable) { $portable } else { Join-Path $ProjectRoot 'gradlew.bat' }
    $proxyArguments = @()
    if ($DevelopmentProxy) {
        $proxyArguments = @("-Dhttp.proxyHost=$($DevelopmentProxy.Host)", "-Dhttp.proxyPort=$($DevelopmentProxy.Port)",
            "-Dhttps.proxyHost=$($DevelopmentProxy.Host)", "-Dhttps.proxyPort=$($DevelopmentProxy.Port)")
    }
    Invoke-Checked $launcher ($proxyArguments + $Arguments)
}

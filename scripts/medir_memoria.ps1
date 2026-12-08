param([int[]]$SizesMiB = @(16, 64))
. "$PSScriptRoot\Environment.ps1"
$engine = Join-Path $ProjectRoot 'engine\target\release\duplicados-engine.exe'
if (-not (Test-Path -LiteralPath $engine)) { throw 'Compila el motor antes de medir memoria.' }
if ($SizesMiB.Count -lt 2 -or ($SizesMiB | Where-Object { $_ -lt 1 -or $_ -gt 256 })) {
    throw 'Indica al menos dos tamaños entre 1 y 256 MiB.'
}
$outputDir = Join-Path $ProjectRoot '.evidence'
New-Item -ItemType Directory -Force -Path $outputDir | Out-Null
$dataset = Join-Path $ProjectRoot ('demo-data\memoria-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $dataset | Out-Null
$results = @()
foreach ($sizeMiB in $SizesMiB) {
    $folder = Join-Path $dataset ([string]$sizeMiB)
    New-Item -ItemType Directory -Path $folder | Out-Null
    $source = Join-Path $folder 'a.bin'
    $stream = [IO.File]::Open($source, [IO.FileMode]::CreateNew)
    try {
        $buffer = New-Object byte[] (1024 * 1024)
        for ($index = 0; $index -lt $buffer.Length; $index++) { $buffer[$index] = [byte]($index % 251) }
        for ($chunk = 0; $chunk -lt $sizeMiB; $chunk++) { $stream.Write($buffer, 0, $buffer.Length) }
        $stream.Flush()
    } finally { $stream.Dispose() }
    Copy-Item -LiteralPath $source -Destination (Join-Path $folder 'b.bin')
    foreach ($threads in @(1, 4)) {
        $start = New-Object Diagnostics.ProcessStartInfo
        $start.FileName = $engine
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.RedirectStandardInput = $true
        $start.RedirectStandardOutput = $true
        $start.RedirectStandardError = $true
        $start.StandardInputEncoding = New-Object Text.UTF8Encoding($false)
        $start.StandardOutputEncoding = New-Object Text.UTF8Encoding($false)
        $process = New-Object Diagnostics.Process
        $process.StartInfo = $start
        $peakBytes = 0L
        try {
            [void]$process.Start()
            $stdoutTask = $process.StandardOutput.ReadToEndAsync()
            $stderrTask = $process.StandardError.ReadToEndAsync()
            $payload = @{ command='scan'; path=$folder; threads=$threads } | ConvertTo-Json -Compress
            $process.StandardInput.WriteLine($payload)
            $process.StandardInput.Close()
            while (-not $process.HasExited) {
                $process.Refresh()
                try { $peakBytes = [Math]::Max($peakBytes, $process.PeakWorkingSet64) } catch { }
                Start-Sleep -Milliseconds 10
            }
            $process.WaitForExit()
            $stdout = $stdoutTask.GetAwaiter().GetResult()
            $stderr = $stderrTask.GetAwaiter().GetResult()
            if ($process.ExitCode -ne 0) { throw "El motor falló: $stdout $stderr" }
            $events = @($stdout -split '\r?\n' | Where-Object { $_.Trim() } | ForEach-Object { $_ | ConvertFrom-Json })
            $report = ($events | Where-Object type -eq 'result' | Select-Object -Last 1).report
            if (-not $report -or $report.scanned -ne 2 -or @($report.groups).Count -ne 1) { throw 'Resultado incorrecto en la medición.' }
            $results += [pscustomobject]@{ file_size_mib=$sizeMiB; threads=$threads; observed_peak_working_set_bytes=$peakBytes; elapsed_ms=$report.elapsed_ms }
        } finally { $process.Dispose() }
    }
}
$memoryStatus = if (@($results | Where-Object { $_.observed_peak_working_set_bytes -le 0 }).Count -eq 0) { 'measured' } else { 'inconclusive' }
$record = [ordered]@{
    status=$memoryStatus; platform=[Environment]::OSVersion.VersionString; timestamp_utc=[DateTime]::UtcNow.ToString('o')
    methodology='PeakWorkingSet64 consultado cada 10 ms; proceso Rust solamente; máximo observado; puede omitir procesos muy breves. No es memoria total de Kotlin ni un límite duro.'
    dataset=$dataset; results=$results
}
$record | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $outputDir 'memoria-windows.json') -Encoding UTF8
$results | Format-Table -AutoSize

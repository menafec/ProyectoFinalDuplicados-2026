param([string]$Video = (Join-Path $PSScriptRoot 'entrega\Video_presentacion.mp4'))
$ErrorActionPreference = 'Stop'
$pending = New-Object 'System.Collections.Generic.List[string]'
foreach ($name in @('Documentacion_proyecto.docx','Guion_video.docx','Presentacion_5_diapositivas.pptx')) {
    if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot "entrega\$name"))) { $pending.Add("Falta $name") }
}
$deck = Join-Path $PSScriptRoot 'entrega\Presentacion_5_diapositivas.pptx'
if (Test-Path -LiteralPath $deck) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($deck)
    try {
        $slides = @($zip.Entries | Where-Object { $_.FullName -match '^ppt/slides/slide\d+\.xml$' })
        if ($slides.Count -lt 1 -or $slides.Count -gt 5) { $pending.Add("Cantidad de diapositivas inválida: $($slides.Count)") }
    } finally { $zip.Dispose() }
}
foreach ($name in @('motor-win32.json','motor-linux.json','ui-windows.png.json','ui-linux.png.json','memoria-windows.json')) {
    $file = Join-Path $PSScriptRoot ".evidence\$name"
    if (-not (Test-Path -LiteralPath $file)) { $pending.Add("Falta evidencia real $name"); continue }
    $record = Get-Content -LiteralPath $file -Raw | ConvertFrom-Json
    if ($record.status -notin @('passed','measured')) { $pending.Add("Evidencia sin aprobar: $name") }
}
$benchmarks = @(Get-ChildItem -Path (Join-Path $PSScriptRoot 'demo-data\resultado-*.json') -File -ErrorAction SilentlyContinue)
if ($benchmarks.Count -lt 1) { $pending.Add('Faltan mediciones reales de rendimiento') }
else {
    $valid = @($benchmarks | Where-Object {
        $measurement = Get-Content -LiteralPath $_.FullName -Raw | ConvertFrom-Json
        $measurement.status -eq 'measured' -and @($measurement.results).Count -eq 6 -and $measurement.duplicate_groups -eq 12
    })
    if ($valid.Count -lt 1) { $pending.Add('Las mediciones de rendimiento no tienen el formato esperado') }
}
if (-not (Test-Path -LiteralPath $Video)) { $pending.Add('Falta el video con tu voz') }
else {
    $stream = [IO.File]::OpenRead($Video)
    try {
        $header = New-Object byte[] 12
        [void]$stream.Read($header,0,12)
        if ([Text.Encoding]::ASCII.GetString($header,4,4) -ne 'ftyp') { $pending.Add('El video no tiene cabecera MP4 reconocible') }
    } finally { $stream.Dispose() }
}
Write-Host 'Esta comprobación verifica archivos y evidencias; no predice la calificación ni evalúa la exposición oral.'
if ($pending.Count) {
    $pending | ForEach-Object { Write-Host "PENDIENTE: $_" }
    exit 1
}
Write-Host 'Archivos y evidencias mínimas presentes. Revisa el contenido y actualiza los resultados de la presentación antes de entregar.'

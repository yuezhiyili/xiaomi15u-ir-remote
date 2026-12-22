param(
    [int]$Port = 8765
)

$simDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$python = (Get-Command python -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source)
if (-not $python) { $python = "python" }

Write-Host "Starting Xiaomi 15 IR Remote Simulator at http://127.0.0.1:$Port" -ForegroundColor Cyan
Write-Host "Directory: $simDir" -ForegroundColor DarkGray
Write-Host "Press Ctrl+C to stop." -ForegroundColor Yellow

& $python -m http.server $Port --bind 127.0.0.1 --directory $simDir

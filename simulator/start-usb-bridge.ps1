param(
    [string]$ComPort = "",
    [string]$AvdSerial = "emulator-5554",
    [int]$TcpPort = 19838
)

$simDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$py = (Get-Command python -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source)
if (-not $py) { $py = "python" }

$argsList = @("$simDir\usb-bridge-to-avd.py", "--avd", $AvdSerial, "--tcp-port", "$TcpPort")
if ($ComPort) {
    $argsList += @("--port", $ComPort)
}

Write-Host "Starting ESP32-C3 USB -> Android Emulator Bridge (TCP $TcpPort)..." -ForegroundColor Cyan
& $py @argsList

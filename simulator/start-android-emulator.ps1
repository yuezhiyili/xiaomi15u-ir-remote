param(
    [string]$AvdName = "Xiaomi15_Sim",
    [string]$SdkRoot = $env:ANDROID_SDK_ROOT
)

if (-not $SdkRoot) { $SdkRoot = $env:ANDROID_HOME }
if (-not $SdkRoot) {
    Write-Error "Please set ANDROID_SDK_ROOT or pass -SdkRoot <path-to-android-sdk>"
    exit 1
}

$emu = Join-Path $SdkRoot "emulator\emulator.exe"
if (-not (Test-Path $emu)) {
    Write-Error "Android Emulator not found at $emu"
    exit 1
}

Write-Host "Starting Android 17 Emulator ($AvdName)..." -ForegroundColor Cyan
& $emu -avd $AvdName -no-boot-anim -gpu auto -feature VirtioInput

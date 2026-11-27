# Builds the phone app, and optionally installs it on a phone plugged in
# with USB debugging switched on.
#
#   .\build.ps1
#   .\build.ps1 -Install
#
# Needs Android Studio (for its Java and the Android SDK its setup wizard
# downloads). Gradle fetches itself through the wrapper, and the first build
# fetches the NDK and CMake into the SDK.
param(
    [switch]$Install
)

$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

if (-not (Test-Path (Join-Path $here 'VirtualPet\app\include\pet_app.h'))) {
    throw 'The VirtualPet folder is empty. Run: git submodule update --init'
}
$studio = 'C:\Program Files\Android\Android Studio\jbr'
if (-not (Test-Path "$studio\bin\java.exe")) { throw "Android Studio's Java was not found at $studio" }
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
if (-not (Test-Path $sdk)) { throw "No Android SDK at $sdk. Open Android Studio once and finish its setup wizard." }

$env:JAVA_HOME = $studio
# Keep Gradle's downloads off the system drive when there is somewhere else for them.
if (Test-Path 'D:\Android') { $env:GRADLE_USER_HOME = 'D:\Android\gradle-home' }
Set-Content -Path (Join-Path $here 'local.properties') -Value ("sdk.dir=" + ($sdk -replace '\\', '/')) -Encoding ascii

Push-Location $here
try {
    & (Join-Path $here 'gradlew.bat') --no-daemon -q :phone:assembleDebug
    if ($LASTEXITCODE -ne 0) { throw "build failed ($LASTEXITCODE)" }
} finally {
    Pop-Location
}

$apk = Join-Path $here 'phone\build\outputs\apk\debug\phone-debug.apk'
Write-Host "built: $apk"

if ($Install) {
    $adb = Join-Path $sdk 'platform-tools\adb.exe'
    & $adb install -r $apk
    if ($LASTEXITCODE -ne 0) { throw "install failed: is the phone plugged in, with USB debugging allowed?" }
    Write-Host 'installed: open "Baandwidth Farms test" on the phone (an app of its own, beside any release)'
}

# Makes the release: a signed app, named for its version, in releases\.
#
#   .\package.ps1        # releases\BaandwidthFarms-Android-<version>.apk
#
# Needs keystore.properties (see phone\build.gradle.kts): the release is signed
# with the owner's key, which is never kept in the project. It refuses to run
# when the changelog has no entry for the version, or when files are uncommitted.
# Publishing is not done here: the ProjectHosting session picks the commit up.
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

$version = (Get-Content (Join-Path $here 'version.txt') -TotalCount 1).Trim()
if (-not (Test-Path (Join-Path $here 'keystore.properties'))) {
    throw 'There is no keystore.properties, so the release cannot be signed. See phone\build.gradle.kts.'
}
if (-not (Select-String -Path (Join-Path $here 'CHANGELOG.md') -Pattern "^## $([regex]::Escape($version)) - " -Quiet)) {
    throw "CHANGELOG.md has no entry headed '## $version - <date>'."
}
if (git -C $here status --porcelain) {
    throw 'There are uncommitted changes. Commit first, so the release is what is in git.'
}

$studio = 'C:\Program Files\Android\Android Studio\jbr'
if (-not (Test-Path "$studio\bin\java.exe")) { throw "Android Studio's Java was not found at $studio" }
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:JAVA_HOME = $studio
if (Test-Path 'D:\Android') { $env:GRADLE_USER_HOME = 'D:\Android\gradle-home' }
Set-Content -Path (Join-Path $here 'local.properties') -Value ("sdk.dir=" + ($sdk -replace '\\', '/')) -Encoding ascii

Push-Location $here
try {
    & (Join-Path $here 'gradlew.bat') --no-daemon -q :phone:assembleRelease
    if ($LASTEXITCODE -ne 0) { throw "build failed ($LASTEXITCODE)" }
} finally {
    Pop-Location
}

$built = Join-Path $here 'phone\build\outputs\apk\release\phone-release.apk'
if (-not (Test-Path $built)) { throw 'The build made no signed app. Is keystore.properties right?' }
$out = Join-Path $here 'releases'
New-Item -ItemType Directory -Force $out | Out-Null
$apk = Join-Path $out "BaandwidthFarms-Android-$version.apk"
Copy-Item $built $apk -Force

$shared = (Get-Content (Join-Path $here 'VirtualPet\firmware\version.txt') -TotalCount 1).Trim()
Write-Host "packaged: $apk"
Write-Host "version $version, shared pet code $shared"
Write-Host ('sha256 ' + (Get-FileHash $apk -Algorithm SHA256).Hash.ToLower())

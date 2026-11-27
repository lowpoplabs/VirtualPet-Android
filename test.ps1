# Runs the watch project's own checks (VirtualPet\sim\*_test.c) on a phone or
# emulator, to show the shared pet code behaves on Android as it does on the
# watch. Run .\build.ps1 first. With more than one device attached, name one:
#
#   .\test.ps1
#   .\test.ps1 -Device emulator-5554
param(
    [string]$Device
)

$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$cmake = Join-Path $sdk 'cmake\3.22.1\bin\cmake.exe'
$tests = 'food_test', 'pet_core_test', 'pet_brain_test', 'pet_growth_test', 'pet_days_test',
         'pet_places_test', 'pet_config_test', 'pet_hearing_test', 'pet_ui_test',
         'pet_exchange_test', 'pet_link_test'
$target = @()
if ($Device) { $target = '-s', $Device }

$abi = (& $adb @target shell getprop ro.product.cpu.abi).Trim()
if ($LASTEXITCODE -ne 0 -or -not $abi) { throw 'No phone or emulator answered. Is one attached, with USB debugging allowed?' }
$build = Get-ChildItem (Join-Path $here 'pet\.cxx\Debug') -Directory -ErrorAction SilentlyContinue |
    ForEach-Object { Join-Path $_.FullName $abi } | Where-Object { Test-Path (Join-Path $_ 'build.ninja') } |
    Select-Object -First 1
if (-not $build) { throw "Nothing has been built for $abi yet. Run .\build.ps1 first." }

& $cmake --build $build --target $tests | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'the tests did not build' }

$failed = 0
# adb reports its progress as if it were an error; that must not stop the run.
$ErrorActionPreference = 'Continue'
foreach ($t in $tests) {
    & $adb @target push (Join-Path $build "tests\$t") "/data/local/tmp/$t" 2>$null | Out-Null
    $out = & $adb @target shell "chmod 755 /data/local/tmp/$t && /data/local/tmp/$t; echo exit=`$?; rm /data/local/tmp/$t"
    $code = ($out | Select-String '^exit=(\d+)').Matches[0].Groups[1].Value
    $last = ($out | Where-Object { $_ -and $_ -notmatch '^exit=' } | Select-Object -Last 1)
    if ($code -eq '0') {
        Write-Host ("pass  {0,-18} {1}" -f $t, $last)
    } else {
        $failed++
        Write-Host ("FAIL  {0,-18} (exit {1})" -f $t, $code)
        $out | Select-Object -Last 15 | ForEach-Object { Write-Host "      $_" }
    }
}
if ($failed) { throw "$failed of $($tests.Count) failed on $abi" }
Write-Host "all $($tests.Count) passed on $abi"

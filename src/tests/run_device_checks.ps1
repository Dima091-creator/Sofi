param(
    [string[]]$Checks = @('SofiAgentChecks'),
    [string]$AndroidSdk = 'C:\Program Files (x86)\Android\android-sdk',
    [string]$Jdk = 'C:\Program Files\Java\jdk-17'
)
# Compiles src + src\tests, converts to dex and runs the given check classes on the connected device with app_process.
$ErrorActionPreference = 'Stop'
$Checks = @($Checks | ForEach-Object { $_ -split ',' } | Where-Object { $_ })
Set-Location (Split-Path -Parent (Split-Path -Parent $PSScriptRoot))
$android = Join-Path $AndroidSdk 'platforms\android-35\android.jar'
$d8 = Join-Path $AndroidSdk 'build-tools\36.0.0\lib\d8.jar'
$adb = Join-Path $AndroidSdk 'platform-tools\adb.exe'
$out = '.\work\device-checks'
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory "$out\classes", "$out\dex" | Out-Null
$sources = @(Get-ChildItem .\src\*.java, .\src\tests\*.java | ForEach-Object { $_.FullName })
& "$Jdk\bin\javac.exe" --release 8 -encoding UTF-8 -nowarn -classpath "$android;.\work\vosk.jar;.\work\jna.jar;.\work\sherpa-onnx.jar" -d "$out\classes" @sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
& "$Jdk\bin\jar.exe" cf "$out\checks.jar" -C "$out\classes" .
& "$Jdk\bin\java.exe" -cp $d8 com.android.tools.r8.D8 --min-api 30 --lib $android --output "$out\dex" "$out\checks.jar" .\work\vosk.jar .\work\jna.jar .\work\sherpa-onnx.jar
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }
Compress-Archive -Force "$out\dex\*.dex" "$out\checks.zip"
& $adb push "$out\checks.zip" /data/local/tmp/sofi-checks.jar | Out-Null
$failed = 0
$installed = ((& $adb shell pm path dev.jarvis.sofi18) -replace '^package:', '').Trim()
foreach ($check in $Checks) {
    $arguments = if ($check -eq 'SofiEngineChecks') { "$installed /data/local/tmp/sofi-engine-fixtures" } else { '' }
    & $adb shell "CLASSPATH=/data/local/tmp/sofi-checks.jar app_process /system/bin dev.jarvis.$check $arguments"
    if ($LASTEXITCODE -ne 0) { $failed++ }
}
if ($failed -gt 0) { throw "$failed check suite(s) failed" }

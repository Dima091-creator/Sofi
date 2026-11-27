param(
    [string]$AndroidSdk = 'C:\Program Files (x86)\Android\android-sdk',
    [string]$Jdk = 'C:\Program Files\Java\jdk-17',
    [string]$Version = '2.4.0'
)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)

function Run([string]$program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) { throw "$program exited with $LASTEXITCODE" }
}

$java = Join-Path $Jdk 'bin\java.exe'
$javac = Join-Path $Jdk 'bin\javac.exe'
$jar = Join-Path $Jdk 'bin\jar.exe'
$sdkTools = Join-Path $AndroidSdk 'build-tools\36.0.0'
$android = Join-Path $AndroidSdk 'platforms\android-35\android.jar'
$sources = @(Get-ChildItem .\src\*.java | ForEach-Object { $_.FullName })

Run $javac (@('--release', '8', '-encoding', 'UTF-8', '-classpath',
    "$android;.\work\vosk.jar;.\work\jna.jar;.\work\sherpa-onnx.jar", '-d', '.\work\java-classes') + $sources)
Run $jar @('cf', '.\work\sofi.jar', '-C', '.\work\java-classes', '.')
Run $java @('-cp', "$sdkTools\lib\d8.jar", 'com.android.tools.r8.D8', '--min-api', '30',
    '--lib', $android, '--output', '.\work\new-dex', '.\work\sofi.jar',
    '.\work\vosk.jar', '.\work\jna.jar', '.\work\sherpa-onnx.jar')
Run $java @('-jar', '.\tools\apktool.jar', 'b', '.\work\release-decoded', '-o', '.\work\rebuilt-code.apk', '-p', '.\work\framework')
Run "$sdkTools\aapt2.exe" @('compile', '--dir', '.\src\resources', '-o', '.\work\sofi-resources.zip')
Run "$sdkTools\aapt2.exe" @('link', '-o', '.\work\manifest.apk', '-I', $android, '--manifest',
    '.\src\AndroidManifest.xml', '--stable-ids', '.\src\resource_ids.txt', '.\work\sofi-resources.zip')
Run 'python' @('.\src\build_lexicon.py')
Run 'python' @('.\src\package_apk.py')
$aligned = ".\work\Sofi-$Version-aligned.apk"
$apk = ".\Sofi-$Version.apk"
Run "$sdkTools\zipalign.exe" @('-f', '-P', '16', '4', '.\work\Sofi-1.19-unsigned.apk', $aligned)
Run $java @('-jar', "$sdkTools\lib\apksigner.jar", 'sign', '--ks', '.\work\sofi-test.jks',
    '--ks-key-alias', 'sofi-test', '--ks-pass', 'pass:android', '--key-pass', 'pass:android',
    '--v4-signing-enabled', 'false', '--out', $apk, $aligned)
Run "$sdkTools\zipalign.exe" @('-c', '-P', '16', '4', $apk)
Run $java @('-jar', "$sdkTools\lib\apksigner.jar", 'verify', '--verbose', $apk)

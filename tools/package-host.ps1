$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$jar = Join-Path $root 'host/build/phone-pc-host.jar'
$out = Join-Path $root 'dist'
$image = Join-Path $out 'PhonePC'
$zip = Join-Path $out 'PhonePC-v0.1.0-alpha.1-windows.zip'

if (-not (Test-Path $jar)) {
    throw 'Build the host first: bash host/build.sh --self-test'
}
if ($env:OS -ne 'Windows_NT') {
    throw 'This package script builds a Windows app image on Windows.'
}
if (-not (Get-Command jpackage -ErrorAction SilentlyContinue)) {
    throw 'JDK 17+ jpackage is required.'
}
New-Item -ItemType Directory -Force -Path $out | Out-Null
if ((Test-Path $image) -or (Test-Path $zip)) {
    throw "Remove the previous package before rebuilding: $image or $zip"
}
$stage = Join-Path ([System.IO.Path]::GetTempPath()) "phonepc-package-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path $stage | Out-Null
Copy-Item $jar $stage

try {
    & jpackage --type app-image `
        --name PhonePC `
        --app-version 1.0.0 `
        --input $stage `
        --main-jar phone-pc-host.jar `
        --main-class com.phonepc.host.Main `
        --dest $out `
        --add-modules java.desktop,java.logging,jdk.httpserver,jdk.crypto.ec `
        --java-options '--add-modules=jdk.httpserver' `
        --jlink-options '--strip-debug --no-man-pages --no-header-files'
    if ($LASTEXITCODE -ne 0) { throw "jpackage failed: $LASTEXITCODE" }
} finally {
    Remove-Item $stage -Recurse -Force
}

if (-not (Test-Path (Join-Path $image 'runtime/bin/keytool.exe'))) {
    throw 'Package is missing runtime keytool; TLS identity cannot be created.'
}
Compress-Archive -Path $image -DestinationPath $zip
Write-Host "Created $zip (unsigned portable app)."

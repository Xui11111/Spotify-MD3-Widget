$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$bt = "$sdk\build-tools\35.0.0"
$androidJar = "$sdk\platforms\android-35\android.jar"
$jdk = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$bt;$env:Path"

$ks = "$root\debug.keystore"
if (-not (Test-Path $ks)) {
    throw "Root debug.keystore not found at $ks! Refusing to generate a new key (would break install -r)."
}

$build = "$root\build"
New-Item -ItemType Directory -Force -Path $build | Out-Null
foreach ($sub in @("gen", "classes", "dex")) {
    $p = "$build\$sub"
    if (Test-Path $p) { Remove-Item -Recurse -Force $p }
    New-Item -ItemType Directory -Force -Path $p | Out-Null
}
foreach ($f in @("res.zip", "unsigned.apk", "aligned.apk", "spotify-md3-widget.apk", "spotify-md3-widget.apk.idsig")) {
    $p = "$build\$f"
    if (Test-Path $p) { Remove-Item -Force $p }
}

Write-Host "[1/7] aapt2 compile"
& "$bt\aapt2.exe" compile --dir "$root\app\src\main\res" -o "$build\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/7] aapt2 link"
& "$bt\aapt2.exe" link -o "$build\unsigned.apk" -I $androidJar --manifest "$root\app\src\main\AndroidManifest.xml" --java "$build\gen" --min-sdk-version 31 --target-sdk-version 35 --version-code 10 --version-name 2.8 "$build\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/7] javac"
$javaFiles = @(Get-ChildItem -Recurse "$build\gen", "$root\app\src\main\java" -Filter "*.java" | ForEach-Object { $_.FullName })
& "$jdk\bin\javac.exe" --release 17 -encoding UTF-8 -cp $androidJar -d "$build\classes" $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/7] d8"
$classFiles = @(Get-ChildItem -Recurse "$build\classes" -Filter "*.class" | ForEach-Object { $_.FullName })
& "$bt\d8.bat" --lib $androidJar --min-api 31 --output "$build\dex" $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/7] Add classes.dex to APK"
Push-Location "$build\dex"
& "$jdk\bin\jar.exe" uf "$build\unsigned.apk" classes.dex
$jarExit = $LASTEXITCODE
Pop-Location
if ($jarExit -ne 0) { throw "jar uf failed" }

Write-Host "[6/7] zipalign"
& "$bt\zipalign.exe" -f -p 4 "$build\unsigned.apk" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[7/7] apksigner (using root debug.keystore)"
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out "$build\spotify-md3-widget.apk" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Get-Item "$build\spotify-md3-widget.apk" | Select-Object FullName, Length
Write-Host "BUILD SUCCEEDED"

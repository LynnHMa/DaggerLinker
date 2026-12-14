param(
    [string]$AndroidSdk = "D:\OpenAI\BuildTools\android-sdk",
    [string]$JdkHome = "C:\Program Files\Java\jdk-17"
)

$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
$OutDir = Join-Path $Root "out"
$KeystorePath = Join-Path $Root "daggerlinker-local.jks"
$ApkOut = Join-Path $OutDir "DaggerLinker-v1.0.1-signed.apk"

# Locate build-tools (supports both 34.0.0 and android-14 naming)
$BuildTools = @(
    (Join-Path $AndroidSdk "build-tools\34.0.0"),
    (Join-Path $AndroidSdk "build-tools\android-14")
) | Where-Object { Test-Path $_ } | Select-Object -First 1

if (-not $BuildTools) {
    throw "Android build-tools not found under $AndroidSdk\build-tools"
}
$PlatformJar = Join-Path $AndroidSdk "platforms\android-34\android.jar"
if (-not (Test-Path $PlatformJar)) {
    throw "android-34 platform jar not found at $PlatformJar"
}

$Javac = Join-Path $JdkHome "bin\javac.exe"
$Java = Join-Path $JdkHome "bin\java.exe"
$Keytool = Join-Path $JdkHome "bin\keytool.exe"
$Aapt2 = Join-Path $BuildTools "aapt2.exe"
$D8Jar = Join-Path $BuildTools "lib\d8.jar"
$ZipAlign = Join-Path $BuildTools "zipalign.exe"
$ApkSignerJar = Join-Path $BuildTools "lib\apksigner.jar"

Write-Host "[1/6] Cleaning output directory..." -ForegroundColor Cyan
if (Test-Path $OutDir) { Remove-Item -Recurse -Force $OutDir }
New-Item -ItemType Directory -Force -Path "$OutDir\res_flat", "$OutDir\gen", "$OutDir\classes", "$OutDir\dex" | Out-Null

Write-Host "[2/6] Compiling & linking Android resources via aapt2..." -ForegroundColor Cyan
& $Aapt2 compile --dir (Join-Path $Root "app\src\main\res") -o (Join-Path $OutDir "res_flat\res.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

& $Aapt2 link `
    -o (Join-Path $OutDir "unaligned.apk") `
    -I $PlatformJar `
    --manifest (Join-Path $Root "app\src\main\AndroidManifest.xml") `
    --java (Join-Path $OutDir "gen") `
    --min-sdk-version 26 `
    --target-sdk-version 34 `
    (Join-Path $OutDir "res_flat\res.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources (zero dependencies)..." -ForegroundColor Cyan
$SrcFiles = Get-ChildItem -Path (Join-Path $Root "app\src\main\java"), (Join-Path $OutDir "gen") -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
$SrcListFile = Join-Path $OutDir "sources.txt"
$SrcFiles | ForEach-Object { '"' + ($_ -replace '\\', '/') + '"' } | Set-Content -Encoding ASCII $SrcListFile

& $Javac --release 11 -encoding UTF-8 -cp $PlatformJar -d (Join-Path $OutDir "classes") "@$SrcListFile"
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Dexing bytecode via d8..." -ForegroundColor Cyan
$ClassFiles = Get-ChildItem -Path (Join-Path $OutDir "classes") -Recurse -Filter "*.class" | ForEach-Object { $_.FullName }
& $Java -cp $D8Jar com.android.tools.r8.D8 --min-api 26 --lib $PlatformJar --output (Join-Path $OutDir "dex") @ClassFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex & running zipalign..." -ForegroundColor Cyan
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$Zip = [System.IO.Compression.ZipFile]::Open((Join-Path $OutDir "unaligned.apk"), [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $Existing = $Zip.GetEntry("classes.dex")
    if ($Existing) { $Existing.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($Zip, (Join-Path $OutDir "dex\classes.dex"), "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
} finally {
    $Zip.Dispose()
}

& $ZipAlign -f -p 4 (Join-Path $OutDir "unaligned.apk") (Join-Path $OutDir "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing & verifying APK..." -ForegroundColor Cyan
if (-not (Test-Path $KeystorePath)) {
    & $Keytool -genkeypair -keystore $KeystorePath -storepass dagger123 -keypass dagger123 `
        -alias daggerlinker -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=DaggerLinker,OU=LynnHMa,O=LynnHMa,L=Shanghai,S=SH,C=CN" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

& $Java -jar $ApkSignerJar sign `
    --ks $KeystorePath `
    --ks-pass pass:dagger123 `
    --key-pass pass:dagger123 `
    --ks-key-alias daggerlinker `
    --out $ApkOut `
    (Join-Path $OutDir "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

& $Java -jar $ApkSignerJar verify --verbose $ApkOut
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$SizeKb = [Math]::Round((Get-Item $ApkOut).Length / 1024.0, 2)
Write-Host ""
Write-Host "BUILD SUCCEEDED: $ApkOut ($SizeKb KB)" -ForegroundColor Green

param(
    [string]$AndroidSdk = "C:\Android\Sdk",
    [string]$BuildToolsVersion = "36.0.0",
    [string]$CompileSdk = "36"
)

$ErrorActionPreference = "Stop"

$Root = $PSScriptRoot
$BuildDir = Join-Path $Root "build"
$ClassesDir = Join-Path $BuildDir "classes"
$AppClassesDir = Join-Path $BuildDir "app-classes"
$ResFlatDir = Join-Path $BuildDir "res-flat"
$DexDir = Join-Path $BuildDir "dex"
$OutDir = Join-Path $BuildDir "out"

$AndroidJar = Join-Path $AndroidSdk "platforms\android-$CompileSdk\android.jar"
$BuildTools = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$Aapt2 = Join-Path $BuildTools "aapt2.exe"
$D8 = Join-Path $BuildTools "d8.bat"
$ZipAlign = Join-Path $BuildTools "zipalign.exe"
$ApkSigner = Join-Path $BuildTools "apksigner.bat"

foreach ($tool in @($AndroidJar, $Aapt2, $D8, $ZipAlign, $ApkSigner)) {
    if (-not (Test-Path $tool)) {
        throw "Required Android SDK file not found: $tool"
    }
}

if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Force -Path $ClassesDir, $AppClassesDir, $ResFlatDir, $DexDir, $OutDir | Out-Null

Write-Host "[1/6] Compiling Java sources..."
$JavaFiles = Get-ChildItem -Recurse (Join-Path $Root "src") -Filter "*.java" | ForEach-Object { $_.FullName }
& javac --release 11 -encoding UTF-8 -cp $AndroidJar -d $ClassesDir @JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[2/6] Filtering compileOnly libxposed stubs & dexing..."
$AppPkgPath = Join-Path $ClassesDir "com"
Copy-Item -Recurse -Force $AppPkgPath (Join-Path $AppClassesDir "com")
$AppClassFiles = Get-ChildItem -Recurse $AppClassesDir -Filter "*.class" | ForEach-Object { $_.FullName }
& $D8 --min-api 35 --lib $AndroidJar --output $DexDir @AppClassFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[3/6] Compiling resources & linking base APK..."
$ResZip = Join-Path $ResFlatDir "res.zip"
$UnalignedApk = Join-Path $BuildDir "unaligned.apk"
& $Aapt2 compile --dir (Join-Path $Root "res") -o $ResZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }
& $Aapt2 link -I $AndroidJar --manifest (Join-Path $Root "AndroidManifest.xml") -o $UnalignedApk $ResZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[4/6] Packaging classes.dex and META-INF/xposed/*..."
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($UnalignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $dexPath = Join-Path $DexDir "classes.dex"
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dexPath, "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null

    $metaDir = Join-Path $Root "assets\META-INF\xposed"
    foreach ($f in Get-ChildItem $metaDir -File) {
        $entryName = "META-INF/xposed/$($f.Name)"
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $f.FullName, $entryName, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally {
    $zip.Dispose()
}

Write-Host "[5/6] Zipaligning..."
$AlignedApk = Join-Path $BuildDir "aligned.apk"
& $ZipAlign -f -p 4 $UnalignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing APK..."
$Keystore = Join-Path $Root "local-release.jks"
if (-not (Test-Path $Keystore)) {
    & keytool -genkeypair -v -keystore $Keystore -storetype PKCS12 -alias fixkey `
        -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass android -keypass android `
        -dname "CN=HyperOSDisplayDeadlockFix, OU=Dev, O=Local, L=CN, S=CN, C=CN" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$FinalApk = Join-Path $OutDir "HyperOSDisplayDeadlockFix-v1.0.0.apk"
& $ApkSigner sign --ks $Keystore --ks-key-alias fixkey --ks-pass pass:android --key-pass pass:android --out $FinalApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

& $ApkSigner verify --print-certs $FinalApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Write-Host "Build succeeded: $FinalApk"

# Builds the native Android APK (no Gradle required).
# Run:  powershell -ExecutionPolicy Bypass -File tools\build_android_native.ps1
#       powershell -ExecutionPolicy Bypass -File tools\build_android_native.ps1 -Abi armv7
#
# Requires JDK 17 + Android SDK (build-tools 34.0.0, platform android-34)
# and the official Stockfish 19 Android binary unpacked into buildtools\sf19.
param(
    [ValidateSet('arm64', 'armv7')]
    [string]$Abi = 'arm64'
)

$ErrorActionPreference = 'Stop'

$root   = Split-Path -Parent $PSScriptRoot
$native = Join-Path $root 'android-native'
$bt     = Join-Path (Split-Path -Parent $root) 'buildtools'
$dist   = Join-Path (Split-Path -Parent $root) 'dist'

$jdk = Get-ChildItem (Join-Path $bt 'jdk') -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $jdk) { throw "JDK not found in $bt\jdk" }
$env:JAVA_HOME = $jdk.FullName
$env:PATH = (Join-Path $jdk.FullName 'bin') + ';' + $env:PATH

$sdk        = Join-Path $bt 'android-sdk'
$buildTools = Join-Path $sdk 'build-tools\34.0.0'
$androidJar = Join-Path $sdk 'platforms\android-34\android.jar'
$aapt2      = Join-Path $buildTools 'aapt2.exe'
$d8         = Join-Path $buildTools 'd8.bat'
$zipalign   = Join-Path $buildTools 'zipalign.exe'
$apksigner  = Join-Path $buildTools 'apksigner.bat'
$keystore   = Join-Path $bt 'debug.keystore'

foreach ($tool in @($aapt2, $d8, $zipalign, $apksigner, $androidJar)) {
    if (-not (Test-Path $tool)) { throw "Missing Android tool: $tool" }
}

$abiDir = if ($Abi -eq 'arm64') { 'arm64-v8a' } else { 'armeabi-v7a' }
$soName = if ($Abi -eq 'arm64') { 'stockfish-android-arm64-universal' } else { 'stockfish-android-armv7-neon' }
$soPath = Join-Path $bt "sf19\$Abi\stockfish\$soName"
if (-not (Test-Path $soPath)) { throw "Missing Stockfish binary: $soPath" }
$outName = if ($Abi -eq 'arm64') { 'ChessReview-native.apk' } else { 'ChessReview-native-armv7.apk' }

$work    = Join-Path $native 'build'
$gen     = Join-Path $work 'gen'
$classes = Join-Path $work 'classes'
$dexDir  = Join-Path $work 'dex'
$resZip  = Join-Path $work 'res.zip'
$baseApk = Join-Path $work 'base.apk'
$unsigned = Join-Path $work 'unsigned.apk'
$aligned  = Join-Path $work 'aligned.apk'
$out      = Join-Path $dist $outName

if (-not (Test-Path $dist)) { New-Item -ItemType Directory -Path $dist | Out-Null }
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory -Path $gen, $classes, $dexDir -Force | Out-Null

# The opening book is shared with the web build; keep a single source of truth.
$bookSrc = Join-Path $root 'data\openings.json'
if (Test-Path $bookSrc) {
    Copy-Item $bookSrc (Join-Path $native 'assets\openings.json') -Force
}

Write-Host "==> stripping BOM from Java sources" -ForegroundColor Cyan
Get-ChildItem (Join-Path $native 'src') -Recurse -Filter *.java | ForEach-Object {
    $bytes = [System.IO.File]::ReadAllBytes($_.FullName)
    if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) {
        $rest = New-Object byte[] ($bytes.Length - 3)
        [Array]::Copy($bytes, 3, $rest, 0, $rest.Length)
        [System.IO.File]::WriteAllBytes($_.FullName, $rest)
        Write-Host "    BOM removed: $($_.Name)"
    }
}

Write-Host "==> aapt2 compile" -ForegroundColor Cyan
& $aapt2 compile --dir (Join-Path $native 'res') -o $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "==> aapt2 link" -ForegroundColor Cyan
& $aapt2 link -o $baseApk `
    -I $androidJar `
    --manifest (Join-Path $native 'AndroidManifest.xml') `
    -A (Join-Path $native 'assets') `
    --java $gen `
    --min-sdk-version 24 --target-sdk-version 34 `
    $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "==> javac" -ForegroundColor Cyan
$javaFiles = @()
$javaFiles += Get-ChildItem (Join-Path $native 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$javaFiles += Get-ChildItem $gen -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$libJars = @(Get-ChildItem (Join-Path $bt 'libs') -Filter *.jar | ForEach-Object { $_.FullName })
$libCp = ($libJars -join ';')

$prevEap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& (Join-Path $jdk.FullName 'bin\javac.exe') -encoding UTF-8 -source 8 -target 8 -nowarn -Xlint:-options `
    -bootclasspath $androidJar -classpath "$androidJar;$libCp" -d $classes @javaFiles 2>&1 |
    ForEach-Object { Write-Host $_ }
$javacExit = $LASTEXITCODE
$ErrorActionPreference = $prevEap
if ($javacExit -ne 0) { throw "javac failed" }

Write-Host "==> jar + d8" -ForegroundColor Cyan
& (Join-Path $jdk.FullName 'bin\jar.exe') cf (Join-Path $work 'classes.jar') -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed" }

$ErrorActionPreference = 'Continue'
& $d8 --release --lib $androidJar --min-api 24 --output $dexDir (Join-Path $work 'classes.jar') $libJars 2>&1 |
    ForEach-Object { Write-Host $_ }
$d8Exit = $LASTEXITCODE
$ErrorActionPreference = $prevEap
if ($d8Exit -ne 0) { throw "d8 failed" }
$dexFile = Join-Path $dexDir 'classes.dex'
if (-not (Test-Path $dexFile)) { throw "classes.dex was not produced" }

Write-Host "==> packing APK ($abiDir)" -ForegroundColor Cyan
python (Join-Path $PSScriptRoot 'pack_native_apk.py') $baseApk $dexFile $unsigned $abiDir $soPath
if ($LASTEXITCODE -ne 0) { throw "packing failed" }

Write-Host "==> zipalign + sign" -ForegroundColor Cyan
& $zipalign -f 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

& $apksigner sign --ks $keystore --ks-pass pass:android --key-pass pass:android `
    --ks-key-alias androiddebugkey --out $out $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

& $apksigner verify $out
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$sizeMb = [math]::Round((Get-Item $out).Length / 1MB, 1)
Write-Host "==> done: $out ($sizeMb MB)" -ForegroundColor Green

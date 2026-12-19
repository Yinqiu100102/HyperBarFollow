# 编译界面源码 -> classes2.dex
# 用法: pwsh -File tools\build_ui.ps1 -AndroidJar <android.jar> -D8Jar <d8.jar> [-OutDex build\ui\classes2.dex]
param(
    [string]$AndroidJar = $env:ANDROID_JAR,
    [string]$D8Jar = $env:D8_JAR,
    [string]$OutDex = ""
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $OutDex) { $OutDex = Join-Path $root "build\ui\classes2.dex" }

$javaHome = $env:JAVA_HOME
if (-not $javaHome) { throw "请设置 JAVA_HOME（JDK 17）" }
$java = Join-Path $javaHome "bin\java.exe"
$javac = Join-Path $javaHome "bin\javac.exe"
foreach ($p in @($javac, $java, $AndroidJar, $D8Jar)) {
    if (-not (Test-Path $p)) { throw "找不到：$p" }
}

$classesDir = Join-Path $root "build\ui-classes"
$jarPath = Join-Path $root "build\ui.jar"
$dexDir = Join-Path $root "build\ui-dex"
Remove-Item -Recurse -Force $classesDir, $dexDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $classesDir, $dexDir, (Split-Path $OutDex) | Out-Null

$src = Get-ChildItem (Join-Path $root "ui\src") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& $javac -nowarn --release 8 -encoding UTF-8 -cp $AndroidJar -d $classesDir @src
if ($LASTEXITCODE -ne 0) { throw "javac 失败（界面）" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
Remove-Item -Force $jarPath -ErrorAction SilentlyContinue
[System.IO.Compression.ZipFile]::CreateFromDirectory($classesDir, $jarPath)

& $java -cp $D8Jar com.android.tools.r8.D8 --min-api 31 --lib $AndroidJar --output $dexDir $jarPath
if ($LASTEXITCODE -ne 0) { throw "d8 失败（界面）" }

Copy-Item -Force (Join-Path $dexDir "classes.dex") $OutDex
Write-Host "OK -> $OutDex"

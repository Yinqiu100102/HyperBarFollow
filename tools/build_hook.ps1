# 编译 Hook 源码 -> classes.dex
#   输入：hook/src/com/hbf/hook/ModernHook.java + hook/apistub/**（libxposed API 编译桩）
#   输出：build/hook/classes.dex（默认）
# 用法：pwsh -File tools\build_hook.ps1 -AndroidJar <android.jar> -D8Jar <d8.jar>
param(
    [string]$AndroidJar = $env:ANDROID_JAR,
    [string]$D8Jar = $env:D8_JAR,
    [string]$OutDex = ""
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $OutDex) { $OutDex = Join-Path $root "build\hook\classes.dex" }

$javaHome = $env:JAVA_HOME
if (-not $javaHome) { throw "请设置 JAVA_HOME（JDK 17）" }
$java = Join-Path $javaHome "bin\java.exe"
$javac = Join-Path $javaHome "bin\javac.exe"
foreach ($p in @($javac, $java, $AndroidJar, $D8Jar)) {
    if (-not (Test-Path $p)) { throw "找不到：$p" }
}

$classesDir = Join-Path $root "build\hook-classes"
$jarPath = Join-Path $root "build\hook.jar"
$dexDir = Join-Path $root "build\hook-dex"
Remove-Item -Recurse -Force $classesDir, $dexDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $classesDir, $dexDir, (Split-Path $OutDex) | Out-Null

# 注意：ModernHook 是 public class，文件名必须叫 ModernHook.java（javac 的硬性要求）
$src = @()
$src += (Get-ChildItem (Join-Path $root "hook\src") -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$src += (Get-ChildItem (Join-Path $root "hook\apistub") -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& $javac -nowarn --release 8 -encoding UTF-8 -cp $AndroidJar -d $classesDir @src
if ($LASTEXITCODE -ne 0) { throw "javac 失败（Hook）" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
Remove-Item -Force $jarPath -ErrorAction SilentlyContinue
# ⚠️ 只把 com\ 打进 dex：hook/apistub 只是编译桩，运行时由 LSPosed 注入真实 API。
#    桩类一旦进 dex 就会和注入实现撞类，Hook 直接失效（这里排掉过，务必保留）。
$comDir = Join-Path $classesDir "com"
if (-not (Test-Path $comDir)) { throw "编译产物里没有 com\ 目录：$classesDir" }
[System.IO.Compression.ZipFile]::CreateFromDirectory($comDir, $jarPath)

& $java -cp $D8Jar com.android.tools.r8.D8 --min-api 31 --classpath $classesDir --lib $AndroidJar --output $dexDir $jarPath
if ($LASTEXITCODE -ne 0) { throw "d8 失败（Hook）" }

Copy-Item -Force (Join-Path $dexDir "classes.dex") $OutDex
Write-Host "OK -> $OutDex"

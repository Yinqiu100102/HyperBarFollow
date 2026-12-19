# 一条命令构建 HyperBarFollow APK
#   1) 编译 Hook   -> build/hook/classes.dex
#   2) 编译界面    -> build/ui/classes2.dex
#   3) apktool 打 base.apk（清单 + 资源 + META-INF/xposed）
#   4) 合并两个 dex -> build/merged.apk
#   5) zipalign + apksigner -> dist/HyperBarFollow-v<Version>.apk
#
# 用法:
#   $env:JAVA_HOME="C:\Program Files\Java\jdk-17"
#   $env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
#   pwsh -File tools\build.ps1 -Version 4.6.1 `
#     -ApktoolJar tools\apktool.jar -FrameworkDir tools\framework `
#     -Keystore keystore\hbf.pfx -KeyPass 你的口令
param(
    [string]$Version = "4.6.1",
    [string]$ApktoolJar = $env:APKTOOL_JAR,
    [string]$FrameworkDir = $env:APKTOOL_FRAMEWORK,
    [string]$Keystore = $env:HBF_KEYSTORE,
    [string]$KeyAlias = "hbf",
    [string]$KeyPass = $env:HBF_KEYPASS,
    [string]$OutApk = ""
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

if ($Version -notmatch '^(\d+)\.(\d+)\.(\d+)$') { throw "Version 应为 x.y.z" }
$vc = [int]$Matches[1] * 10000 + [int]$Matches[2] * 100 + [int]$Matches[3]
if (-not $OutApk) { $OutApk = Join-Path $root "dist\HyperBarFollow-v$Version.apk" }

$javaHome = $env:JAVA_HOME
if (-not $javaHome) { throw "请设置 JAVA_HOME（JDK 17）" }
$java = Join-Path $javaHome "bin\java.exe"
$sdk = $env:ANDROID_HOME
if (-not (Test-Path $sdk)) { throw "请设置 ANDROID_HOME（Android SDK）" }

$androidJar = Join-Path $sdk "platforms\android-35\android.jar"
if (-not (Test-Path $androidJar)) {
    $androidJar = (Get-ChildItem (Join-Path $sdk "platforms") -Recurse -Filter android.jar |
        Sort-Object FullName -Descending | Select-Object -First 1).FullName
}
if (-not (Test-Path $androidJar)) { throw "找不到 android.jar" }
$bt = Get-ChildItem (Join-Path $sdk "build-tools") -Directory | Sort-Object Name -Descending | Select-Object -First 1
$d8Jar = Join-Path $bt.FullName "lib\d8.jar"
$apksigner = Join-Path $bt.FullName "lib\apksigner.jar"
$zipalign = Join-Path $bt.FullName "zipalign.exe"
foreach ($p in @($ApktoolJar, $FrameworkDir, $Keystore, $d8Jar, $apksigner, $zipalign)) {
    if (-not (Test-Path $p)) { throw "找不到：$p" }
}

$buildDir = Join-Path $root "build"
New-Item -ItemType Directory -Force $buildDir | Out-Null

# 1) 版本号写进 apk/apktool.yml（apktool 会把它编进二进制清单）
$ymlPath = Join-Path $root "apk\apktool.yml"
$yml = Get-Content -Raw -Encoding UTF8 $ymlPath
$yml = $yml -replace 'versionCode: \d+', "versionCode: $vc"
$yml = $yml -replace 'versionName: [\d.]+', "versionName: $Version"
[System.IO.File]::WriteAllText($ymlPath, $yml, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "== version $Version ($vc)"

# 2) 编译两个 dex
& (Join-Path $PSScriptRoot "build_hook.ps1") -AndroidJar $androidJar -D8Jar $d8Jar -OutDex (Join-Path $buildDir "hook\classes.dex")
if ($LASTEXITCODE -ne 0) { throw "build_hook 失败" }
& (Join-Path $PSScriptRoot "build_ui.ps1") -AndroidJar $androidJar -D8Jar $d8Jar -OutDex (Join-Path $buildDir "ui\classes2.dex")
if ($LASTEXITCODE -ne 0) { throw "build_ui 失败" }

# 3) apktool 打包
#    ⚠️ 必须先删 apk\build —— apktool 会缓存“已编译清单”，只改 apktool.yml 时它不会重编，
#       结果 versionCode/versionName 停留在上一次构建（踩过这个坑）。
Remove-Item -Recurse -Force (Join-Path $root "apk\build") -ErrorAction SilentlyContinue
$tmpDir = Join-Path $buildDir "tmp"
New-Item -ItemType Directory -Force $tmpDir | Out-Null
& $java "-Djava.io.tmpdir=$tmpDir" -jar $ApktoolJar b -p $FrameworkDir -o (Join-Path $buildDir "base.apk") (Join-Path $root "apk")
if ($LASTEXITCODE -ne 0) { throw "apktool 失败" }

# 4) 合并 dex
$py = (Get-Command python -ErrorAction SilentlyContinue).Source
if (-not $py) { throw "需要 python3" }
& $py (Join-Path $PSScriptRoot "merge_dex.py") `
    (Join-Path $buildDir "base.apk") `
    (Join-Path $buildDir "hook\classes.dex") `
    (Join-Path $buildDir "ui\classes2.dex") `
    (Join-Path $buildDir "merged.apk")
if ($LASTEXITCODE -ne 0) { throw "merge_dex 失败" }

# 5) zipalign + 签名
New-Item -ItemType Directory -Force (Split-Path $OutApk) | Out-Null
& $zipalign -f 4 (Join-Path $buildDir "merged.apk") (Join-Path $buildDir "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }
& $java -jar $apksigner sign --ks $Keystore --ks-type PKCS12 --ks-key-alias $KeyAlias --ks-pass "pass:$KeyPass" --out $OutApk (Join-Path $buildDir "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "签名失败" }
& $java -jar $apksigner verify $OutApk
if ($LASTEXITCODE -ne 0) { throw "签名校验失败" }
Write-Host "OK -> $OutApk"

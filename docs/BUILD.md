# 构建说明（v4.7.1）

## 产物形态

一个 APK 里两个 dex：

| 文件 | 内容 | 包名 |
|---|---|---|
| `classes.dex` | Hook（`hook/src` 编译） | `com.hbf.hook` |
| `classes2.dex` | 界面（`ui/src` 编译） | `com.hbf.hyperui` |

`apk/` 是 apktool 解码出来的工程：清单、资源、`unknown/META-INF/xposed/*`（apktool 会把这些原样带回 APK）。
`apk/` 里**没有 smali**，所以 apktool 打出来的 `base.apk` 不含 dex，两个 dex 由 `tools/merge_dex.py` 注入。

## 依赖

| 依赖 | 用途 |
|---|---|
| JDK 17（`javac`/`java`） | 编译与 d8 运行 |
| `platforms/android-35/android.jar` | 编译 classpath |
| `build-tools/*/lib/d8.jar` | Java bytecode → dex |
| `build-tools/*/lib/apksigner.jar` + `zipalign.exe` | 签名与对齐 |
| apktool 3.x + framework | 重打包清单/资源 |
| Python 3 | 合并 dex |
| 签名密钥（PKCS12） | `apksigner sign` |

## 一条命令

```powershell
$env:JAVA_HOME    = "C:\Program Files\Java\jdk-17"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

pwsh -File tools\build.ps1 -Version 4.7.1 `
  -ApktoolJar   C:\tools\apktool.jar `
  -FrameworkDir C:\tools\framework `
  -Keystore     C:\keys\hbf.pfx -KeyAlias hbf -KeyPass 你的口令
```

`build.ps1` 做五件事：写版本号 → 编译 Hook → 编译界面 → apktool 打包 → 合并 dex → 对齐签名。
版本号规则：`versionCode = major*10000 + minor*100 + patch`（4.7.1 → 40701）。

## 分步执行

```powershell
# 1) Hook -> build\hook\classes.dex
pwsh -File tools\build_hook.ps1 -AndroidJar $androidJar -D8Jar $d8Jar

# 2) 界面 -> build\ui\classes2.dex
pwsh -File tools\build_ui.ps1 -AndroidJar $androidJar -D8Jar $d8Jar

# 3) 清单/资源 -> build\base.apk
#    ⚠️ 先删 apk\build：apktool 会缓存“已编译清单”，只改 apktool.yml 里的版本号它不会重编
java -Djava.io.tmpdir=<绝对 tmp 路径> -jar apktool.jar b -p <framework 目录> -o build\base.apk apk

# 4) 合并
python tools\merge_dex.py build\base.apk build\hook\classes.dex build\ui\classes2.dex build\merged.apk

# 5) 对齐 + 签名
zipalign -f 4 build\merged.apk build\aligned.apk
java -jar apksigner.jar sign --ks hbf.pfx --ks-type PKCS12 --ks-key-alias hbf --ks-pass pass:你的口令 `
  --out dist\HyperBarFollow-v4.7.1.apk build\aligned.apk
```

## 校验

```powershell
aapt2 dump badging dist\HyperBarFollow-v4.7.1.apk   # versionCode/versionName/launchable-activity
java -jar apksigner.jar verify dist\HyperBarFollow-v4.7.1.apk
```

应当看到：

- `package: … versionCode='40701' versionName='4.7.1'`
- `launchable-activity: name='com.hbf.hyperui.MainActivity'`
- APK 内条目包含 `META-INF/xposed/{module.prop,scope.list,java_init.list}`、`classes.dex`、`classes2.dex`

## 常见坑

1. **版本号没变**：apktool 用了缓存清单。删 `apk\build` 再打（`build.ps1` 已自动删）。
2. **模块不被 LSPosed 识别**：`META-INF/xposed/*` 丢了。这些文件必须在 `apk/unknown/META-INF/` 下，
   放在 `apk/META-INF/` 顶层 apktool **不会**带回 APK。
3. **javac 报「类 ModernHook 是公共的, 应在名为 ModernHook.java 的文件中声明」**：
   Hook 源码文件名必须正好是 `ModernHook.java`（`hook/baseline-v4.0.4/` 里的历史文件同理，
   想编译它得先改名或复制到 `hook/src`）。
4. **d8 报 classpath 错**：`--lib` 要给 android.jar；编译 apistub 时要和 Hook 一起编（同一批 `javac` 输入）。
5. **装完没反应**：Hook 在 system_server，必须重启；界面改动不需要重启。

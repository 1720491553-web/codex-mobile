# 从源码构建和验证

[项目首页](../README.md) · [安装说明](guide.md) · [第三方组件](../THIRD_PARTY_NOTICES.md)

日常连接手机可以直接下载[电脑端 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip)和[安卓 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk)。以下步骤供持有**完整仓库源码**的开发者使用，示例环境为 Windows PowerShell。

## 源码导航

| 路径 | 用途 |
| --- | --- |
| `android/java/com/xiaoyu/codexmobile/` | 原生 Java 界面、流式渲染、相机、配对与预览 |
| `android/AndroidManifest.xml`、`android/res/` | 版本、权限、主题和透明图标 |
| `server.js` | 本机桥接、Codex 子进程、HTTP、SSE 和文件传输 |
| `lib/config.js`、`lib/thread-store.js` | 运行目录、配对状态、默认配置与会话数据库 |
| `pair.html`、`index.html` | 电脑配对管理页和独立浏览器客户端。安卓应用使用原生控件。 |
| `tests/` | 临时数据库、模拟 RPC、文件传输、二维码和离线 UI 回归 |
| `skills/codex-mobile/` | 电脑端启动器、配对与项目维护指引 |

## 准备工具链

- [Node.js](https://nodejs.org/zh-cn/download) 24.x，支持内置 `node:sqlite`。桥接和 Node 测试均不需要安装 npm 包。
- JDK 17、Android SDK Platform 34、Build-Tools 34.0.0。需有 `aapt.exe`、`aapt2.exe`、`d8.bat`、`apksigner.bat` 和 `zipalign.exe`。
- [ZXing Core 3.5.3](https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar)。本版所用 JAR 的 SHA256 为 `8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82`。
- 构建离线演示包还需要 Python 3。工具链、依赖及签名材料均需自行准备。

在仓库根目录打开 PowerShell，根据实际安装位置修改下列路径。

```powershell
$env:JAVA_HOME = 'C:\Tools\jdk-17'
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:ANDROID_BUILD_TOOLS = Join-Path $sdk 'build-tools\34.0.0'
$env:ANDROID_JAR = Join-Path $sdk 'platforms\android-34\android.jar'
$env:ZXING_JAR = 'C:\Tools\core-3.5.3.jar'
Get-FileHash -Algorithm SHA256 -LiteralPath $env:ZXING_JAR
```

## 测试与构建

```powershell
node tests/android/run-pairing.js
node tests/android/run-files.js
node --test tests/pair-page.test.js tests/sync.test.js tests/files.test.js
.\build-android.ps1 -Unsigned
```

配对和文件检查使用 Java。Node 测试使用临时目录、虚构会话和模拟 RPC，需要能访问本机随机回环端口，无须登录或启动真实桥接。测试不会发送模型请求。

未签名产物位于 `android/build/`，仅适合检查构建结果。要安装自行构建的 APK，请使用自己保管的签名库及别名。下例中的路径是占位符，请换成本机绝对路径，口令按提示输入。

```powershell
.\build-android.ps1 -Keystore 'D:\Private\my-release.jks' -KeyAlias 'my-key'
```

签名成功后脚本将 APK 输出到项目根目录。自行签名的 APK 无法覆盖不同签名的同包名应用。如需并行检查界面，请使用下方隔离包，保留原应用和配对数据。禁止提交签名库、密钥、口令、运行日志及 `state.json`。

## 离线演示包

```powershell
python tests/android/build-preview.py
& "$env:ANDROID_BUILD_TOOLS\aapt.exe" dump badging .\android\build\offline\preview.apk
```

脚本在临时目录复制原生代码，替换网络请求、注入虚构数据并移除权限。输出包名为 `com.xiaoyu.codexmobile.qa`，使用独立测试签名。确认包名和权限后再安装到测试设备。在只连接一台测试设备且已安装 adb 时可运行下面的命令。

```powershell
adb install -r .\android\build\offline\preview.apk
adb shell am start -n com.xiaoyu.codexmobile.qa/com.xiaoyu.codexmobile.MainActivity --es screen sample --es theme light
```

可将 `sample` 换成 `draft`、`readonly`、`stream` 或 `sheet`。单独使用构建脚本的 `-TestPackage` 参数只会调整包名和内容提供者标识，隔离演示必须运行 `build-preview.py`。

## 电脑桥接的可选配置

在启动桥接前设置环境变量。首次启动后部分设置会保存在本机的 `state.json`，已有配置的工作目录可在手机端更改。

| 变量 | 默认值或用途 |
| --- | --- |
| `CODEX_MOBILE_BIN` | 优先使用本机安装目录的 Codex，否则从 PATH 查找。也可指定可执行文件完整路径。 |
| `CODEX_HOME` | 用户目录下的 `.codex`，含电脑端配置与会话索引 |
| `CODEX_MOBILE_DATA` | 直接运行时默认是桥接程序目录，Skill 启动器默认使用 `%LOCALAPPDATA%\CodexRemote\bridge`。可设为本人专用、可写的绝对路径，用于保存状态和日志。 |
| `CODEX_MOBILE_CWD` | 初始工作区默认为用户目录中的 `CodexWorkspace` |
| `CODEX_MOBILE_HOST`、`CODEX_MOBILE_PORT` | 默认 `0.0.0.0` 和 `8787`，可限制监听地址或修改端口 |
| `CODEX_MOBILE_PAIR_PORT` | 默认 `8788`。配对管理页仅监听 `127.0.0.1`。 |
| `CODEX_MOBILE_REMOTE_URL` | 可选的 HTTPS 根地址，需要先建立可信的反向代理或隧道 |

公开版启动器默认不打开远程隧道。桥接新建和恢复任务时请求 `workspace-write`，不会自动批准额外操作。桥接对桌面端会话索引、默认设置和文件的访问独立于任务沙箱。请只在可信环境使用，避免把本机数据目录放到共享文件夹或项目工作区中。

## 核对 v1.8.0 发布包

```powershell
Get-FileHash -Algorithm SHA256 .\CodexRemote-v1.8.0.apk
& "$env:ANDROID_BUILD_TOOLS\apksigner.bat" verify --verbose --print-certs .\CodexRemote-v1.8.0.apk
```

- [发布资产校验清单](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/SHA256SUMS.txt)涵盖正式 APK、电脑桥接包与技能包。
- 包名 `com.xiaoyu.codexmobile`，版本 `1.8.0`，版本号 `11`，最低 API 26，目标 API 34。
- APK SHA256 为 `e9e3343888ecdd1bb5b718995aeb04e3efad06f0613205462a0827f326f9dc0f`。
- 签名证书 SHA256 为 `6840d6d5fbf868292d812c756d5852276aa32b6b25dba4fbb0145ab4702700a1`。

更换本地编译工具、签名密钥或构建方式可能影响 APK 哈希。以上校验值仅用于核对已发布的原始文件。

# 从干净源码构建 v1.10.0

[项目首页](../README.md) · [普通安装教程](guide.md) · [依赖和许可](../THIRD_PARTY_NOTICES.md) · [发布说明](release-1.10.0.md)

以下命令从完整源码的根目录执行，适用于 Windows x64。普通用户直接下载[发布包](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.10.0)即可，无需安装这些构建工具。项目不附带编译工具链和签名密钥。

## 电脑端

准备 Git、Node.js 24.x（内置 SQLite）和 npm。用干净目录检出发布标签，勿在运行中的桥接目录执行依赖安装。

```powershell
git clone --branch v1.10.0 https://github.com/1720491553-web/codex-mobile.git
Set-Location codex-mobile
npm ci --ignore-scripts --no-audit --no-fund
node scripts/bundle-relay.js
.\skills\codex-mobile\start.cmd -Check
.\scripts\relay-setup.cmd -Check
```

依赖来自 `package-lock.json`，请保留平台可选依赖。Windows x64 使用 npm 对应的原生数据通道模块。两条检查命令均不启动桥接、不连接服务器。确认已有 Codex 可正常使用且没有旧桥接在途任务，再双击 `skills\codex-mobile\start.cmd`。根目录的 `start-bridge.vbs` 为同一启动器的快捷入口。

### 本机配置

查看[环境变量示例](../.env.example)。启动器从进程环境读取变量，不会自动载入文件。例如在当前 PowerShell 设置 `$env:CODEX_MOBILE_STUN='off'` 后从同一窗口启动。模型服务地址与认证由电脑原有 Codex 配置管理。本项目无需第二份密钥。

| 变量 | 作用 |
| --- | --- |
| `CODEX_MOBILE_BIN` | 可指定兼容 app-server 的可执行文件完整路径，默认查本机安装或 PATH |
| `CODEX_HOME` | 电脑端本地设置及会话索引位置，默认在用户目录的 .codex |
| `CODEX_MOBILE_DATA` | 技能启动器默认使用 `%LOCALAPPDATA%\CodexRemote\bridge`，直接运行 `node server.js` 默认使用程序目录。为数据选本人专用、可写且位于工作区外的目录 |
| `CODEX_MOBILE_CWD` | 首次使用的工作区，默认在用户目录的 CodexWorkspace |
| `CODEX_MOBILE_HOST`、`CODEX_MOBILE_PORT` | 业务接口默认监听 `0.0.0.0` 的 8787 端口。只在可信专用网络允许访问。WebRTC 与中继转入的请求还需要回环访问 |
| `CODEX_MOBILE_PAIR_PORT` | 管理页默认只在 `127.0.0.1` 的 8788 端口提供服务 |
| `CODEX_MOBILE_STUN` | 默认关闭。按需指定最多三个以逗号分隔的 stun:主机:端口，设为 off 可关闭 |

桥接要求任务使用 `workspace-write`，任务不能自动获取沙箱外的额外权限。桥接本身还会读写电脑会话索引、工作区和默认配置。不要公开服务端口、导出运行目录或让多个实例共享一个数据目录。

## 原生 Android

使用 JDK 17、Android SDK Platform 34、Build-Tools 34.0.0、PowerShell 7 或 Windows PowerShell 5.1。后者需符合本机脚本执行策略。准备两项依赖并核对 SHA256。

| 构建依赖 | SHA256 |
| --- | --- |
| [ZXing Core 3.5.3](https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar) | `8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82` |
| [WebRTC Android prefixed stripped 150.7871.10](https://repo.maven.apache.org/maven2/io/github/webrtc-sdk/android-prefixed-stripped/150.7871.10/android-prefixed-stripped-150.7871.10.aar) | `9032a662101426b384b2a24c4badb2a6706cf53486591c6de00e0e2f033d21a6` |

按自己的工具安装位置修改以下示例。构建脚本会核对 WebRTC 存档，编译 Java 与资源，生成 DEX 并打入对应的原生库和许可文本。

```powershell
$env:JAVA_HOME = 'C:\Tools\jdk-17'
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:ANDROID_BUILD_TOOLS = Join-Path $sdk 'build-tools\34.0.0'
$env:ANDROID_JAR = Join-Path $sdk 'platforms\android-34\android.jar'
$env:ZXING_JAR = 'C:\Tools\core-3.5.3.jar'
$env:WEBRTC_AAR = 'C:\Tools\android-prefixed-stripped-150.7871.10.aar'
Get-FileHash -Algorithm SHA256 -LiteralPath $env:ZXING_JAR,$env:WEBRTC_AAR
.\build-android.ps1 -Unsigned
.\build-android.ps1 -Unsigned -Abi arm64-v8a
```

产物在 `android/build/`。通用版包含 arm64-v8a、armeabi-v7a、x86、x86_64。带 `-unsigned` 的文件不可直接安装。自建包使用自己的密钥，在私密终端指定 `-Keystore` 和 `-KeyAlias`，由脚本提示本机输入口令。不要把口令放入命令行或仓库。只有原签名才能覆盖官方发布渠道的旧包，运行测试应使用隔离包名。

## 验证

```powershell
$env:CODEX_BASH = Join-Path (Split-Path (Split-Path (Get-Command git).Source)) 'usr\bin\sh.exe'
node --test tests/*.test.js
node tests/android/run-pairing.js
node tests/android/run-files.js
node tests/android/run-relay.js
python tests/android/build-preview.py
```

Node 测试使用临时目录和虚构数据。安装器测试使用 Bash 与隔离的命令替身。若找不到 Bash，对应测试会跳过，请查看汇总。预览包 `android/build/offline/preview.apk` 必须是 `com.xiaoyu.codexmobile.qa`，无网络权限，签名与正式版分离。Python 3 用于隔离构建。Android 设备测试按[测试说明](../tests/README.md)执行。

## 维护者发布

1. 检查清单、版本号、MITNC-1.0、历史 MIT 和第三方声明。签名后确认包名 `com.xiaoyu.codexmobile`、版本 1.10.0 / 13、最低 API 26、目标 API 34，与上版证书一致。原发布证书 SHA256 为 `6840d6d5fbf868292d812c756d5852276aa32b6b25dba4fbb0145ab4702700a1`。
2. 在空目录中按[脚本说明](../scripts/README.md)生成分发包，执行包内自检。不要把 `state.json`、实机数据、签名材料、构建缓存或完整依赖目录提交到 Git。上传到 Releases 的 APK 必须通过覆盖安装与签名检查。
3. 选择已检查的提交创建对应标签。上传审核过的发布目录文件、校验清单与[中文版说明](release-1.10.0.md)。重新下载附件并比较 SHA256，同时验证标签源码能构建。不要用新附件覆盖历史版本。

在已下载的目录中执行以下命令。为兼容 Windows SDK 的路径处理，先切换到 APK 所在目录，传入英文文件名。

```powershell
Get-FileHash -Algorithm SHA256 .\CodexRemote-v1.10.0.apk
& "$env:ANDROID_BUILD_TOOLS\apksigner.bat" verify --verbose --print-certs CodexRemote-v1.10.0.apk
& "$env:ANDROID_BUILD_TOOLS\zipalign.exe" -c 4 CodexRemote-v1.10.0.apk
```

对照[发布校验清单](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/SHA256SUMS.txt)。自行编译的 ZIP 时间戳和签名可能会改变哈希，核对源码构建时应逐项比对未签名负载。

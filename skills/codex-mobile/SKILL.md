---
name: codex-mobile
description: 处理「Codex 远程」原生 Android 客户端和配套电脑桥接服务的配对、连接排查、会话与产物同步、离线回归和签名发布。用户提到 codex-mobile、雷电中的 Codex 远程、手机连接本机 Codex 或该项目的 APK 时使用。
---

# Codex 远程

发布包内，`SKILL.md`、`start.cmd`、`start.cjs` 和 `bridge/` 位于同一目录。`bridge/` 内含本机服务及配对页，无需再装独立桥接包。完整源码中，启动器会使用仓库根目录的 `server.js`。开发前先看 [项目说明和图文教程](https://github.com/1720491553-web/codex-mobile)。维护现有部署时，沿用原数据目录、启动方式和端口，勿改动已有的配对文件。

## 保护正在使用的连接

- 用 `GET /health` 检查桥接。默认只报告健康状态、就绪状态和进程号。桥接承载当前对话时，禁止打开、新建、切换、归档或修改真实会话，禁止调用 `/api/send` 测试。不要启动已配对的正式客户端做巡检。
- 不停止 ChatGPT.exe 或桌面 Codex 的 app-server。避免重启运行中的桥接。确需重启时先告知影响并确认可中断。保留原有 `state.json`、配对偏好和签名密钥。
- 不在对话、截图、日志或分发包中放入完整配对链接、二维码、令牌、签名口令、密钥文件或真实会话数据。不要把服务目录整体打包。

## 连接电脑

在电脑本机检查默认地址，若项目已配置不同端口则按本机配置调整。

```powershell
Invoke-RestMethod -Uri 'http://127.0.0.1:8787/health' -TimeoutSec 5 | Select-Object ok,ready,pid
```

1. 若服务正在初始化，稍后复查。若服务确实未启动且用户要求启动，用技能目录的 `.\start.cmd -Check` 检查 Node 和 SQLite，通过后用 `.\start.cmd` 运行。启动器默认把数据保存在 `%LOCALAPPDATA%\CodexRemote\bridge`，不自动启动公网隧道。只有用户明确需要跨网络访问时，才按 README 单独设置隧道。独立桥接包可以在原部署目录用 `node server.js`，默认数据目录与程序目录相同。桥接默认监听所有网卡，配对管理页只监听本机回环地址。
2. 需要配对时，由用户在电脑本机打开 `http://127.0.0.1:8788/pair`，默认 `8787/pair` 也会跳转。局域网优先选择同一网络下手机可达的网卡。跨网络可选「远程隧道」，电脑端建立反向隧道后无需自有公网 IP。第三方隧道会转发流量，先说明隐私影响。临时隧道重连后地址可能变化，须重新核对。
3. 手机可以扫码，也可以在电脑配对页点「复制链接」，再从欢迎页或设置中的「粘贴配对链接」进入。模拟器还可选择「从图片识别二维码」。核对电脑地址，连接验证成功后才保存。浏览器地址栏不是配对链接。
4. 排查失败时先看服务是否就绪，再区分网卡、VPN、系统防火墙、隧道地址变化和配对失效。无需索取配对链接或凭证。详见项目 `docs/pairing.md`。

## 维护客户端和同步逻辑

- v1.8.0 的正式包为 `com.xiaoyu.codexmobile`，版本号 11，APK 为 `CodexRemote-v1.8.0.apk`。后续版本以当前清单和已签名安装包为准。
- 保持纯原生 Android、透明云朵图标、浅色、深色和跟随系统。默认用户名「我」，应用名「Codex 远程」。主界面、系统栏、文件读取和配对逻辑位于 `android/java/com/xiaoyu/codexmobile/`。网页只用于浏览器和配对。
- 会话模型与思考强度按会话 ID 读写，电脑修改要同步回来。新对话取默认值，草稿和附件按会话隔离。归档双向同步，归档和电脑端只读任务须限制输入。旧请求的结果不能覆盖新选择。
- 服务端重点查看 `server.js`、`lib/config.js` 和 `lib/thread-store.js`。SSE 增量只更新对应消息。最终产物按会话与回合记录在 `filesByTurn` 中，新对话不复用上一回合文件。交付时把成品放在当前工作区的 `outputs` 下并给出明确文件链接。
- 插件、技能、MCP 和联网搜索可把使用请求加入草稿。实际执行依赖电脑端配置和用户发送。区分已显示、已加入草稿、实际执行成功三种结果。

## 离线验证和正式发布

维护者从完整源码根目录按 docs/build.md 配置工具链。同步测试使用临时数据目录、虚构会话和模拟 RPC，避免指向真实数据目录。

```powershell
node tests/android/run-pairing.js
node tests/android/run-files.js
node --test tests/pair-page.test.js tests/sync.test.js tests/files.test.js
python tests/android/build-preview.py
```

1. 通过 `aapt dump badging` 确认 `android/build/offline/preview.apk` 包名为 `com.xiaoyu.codexmobile.qa` 且没有网络权限。使用独立测试签名，在指定模拟器上只对 QA 包操作和截图。每次交互前核对前台包名，结束时还原改过的显示设置。
2. 发布前比对清单、已交付 APK 和设备版本。递增版本号，使用项目自带 `.\build-android.ps1` 和原正式密钥，通过本机签名配置提供口令。签名材料缺失时保留旧正式包，禁止用测试签名替代。
3. 用 `apksigner verify --verbose --print-certs` 核对正式证书与上一版一致，检查包名、版本、原生 DEX、透明图标和 APK 对齐。在获授权的设备使用 `adb install -r` 覆盖安装并只读核对版本。不要卸载应用或清空配对。
4. 逐份核对项目、桌面和对话交付文件的 SHA256。更新交接文档，给出正式安装包、技能文件和中文说明。明确区分离线界面实测、模拟同步和真实设备联网测试。

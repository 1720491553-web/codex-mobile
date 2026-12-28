---
name: codex-mobile
description: 在 Windows 上安装、连接和排查「Codex 远程」原生 Android 客户端。用于扫码或免扫码配对、局域网与 WebRTC 直连、可选自建 HTTPS 中继、断线恢复、每会话配置、归档、附件与产物同步，也适用于隔离测试和签名发布。
---

# Codex 远程 · 1.9.0

先确认用户需要安装、排障还是开发。使用用户指定的部署位置。发布包里的 `SKILL.md`、`start.cmd`、`start.cjs`、`references/` 与 `bridge/` 在同一级。源码模式下启动器会在仓库根目录定位 `server.js`。仅复制这个说明文件不能启动桥接。

## 安装电脑包

新用户下载完整 Skill 或 Codex 本地插件 ZIP，选一种即可。先把整个压缩包解压到固定位置，双击外层 `install.cmd` 安装，成功后再双击 `start.cmd` 启动。Skill 默认安装在 `%USERPROFILE%\.agents\skills\codex-mobile`，兼容已有的 `%CODEX_HOME%\skills` 目录。插件通过 Codex CLI 注册本地源 `codex-remote-local`，请保留解压目录。发现同名旧版时先保留数据，按[图文安装指南](https://github.com/1720491553-web/codex-mobile/blob/main/docs/desktop.md)迁移。

连接设置中的「消息流」应显示「实时推送」。若显示「兼容模式」，请核对电脑是否仍在使用旧进程。旧桥接正在工作时使用新版独立入口，不能直接重启。


## 先保护正在进行的工作

- 检查现有服务只用本机 `GET /health`。默认只显示是否正常、是否就绪、进程号和版本。不要通过打开会话、发送消息、归档、切换模型或写入设置来测试。需要验证时使用隔离的测试夹具。
- 禁止终止桌面客户端及其 app-server。若桥接正承载用户会话，保持运行。确需中断时，先说明影响、等用户确认维护窗口。保留原数据目录和 `state.json`。不要把新版文件直接覆盖到运行目录。
- 连接码、回传码、二维码、设备凭据、中继配置、签名材料和真实对话不得出现在对话、日志、截图或发布包。不要让用户发送密钥或导出配置。不要公开桥接和配对端口，也不要关闭 TLS 校验。

## 启动与配对

1. 确认 Windows x64 上已有可用的 Codex 和支持内置 SQLite 的 Node.js，推荐 24.x。模型服务沿用电脑现有配置，不要求在手机填写 API 密钥。完整技能包已含 Windows 运行依赖，不需要另装桥接。
2. 在技能文件夹运行下列只读检查。端口与本机配置不同时使用实际值。检查失败要区分尚未启动、版本不符、端口冲突和初始化中。

```powershell
.\start.cmd -Check
Invoke-RestMethod -Uri 'http://127.0.0.1:8787/health' -TimeoutSec 5 | Select-Object ok,ready,pid,version
```

3. 默认运行 `.\start.cmd` 并保留窗口。默认数据在 `%LOCALAPPDATA%\CodexRemote\bridge`。启动器检测到旧版会保留其进程。旧版跨网已不可用，新版跨网需要手机与桥接都升级并重新配对。旧桥接仍有任务时，可以由用户双击独立启动器 `start-parallel.cmd`。该入口使用 8797 和 8798 两个端口，数据固定保存在 `%LOCALAPPDATA%\CodexRemote\bridge-v2-parallel`。检查时用 `.\start-parallel.cmd -Check` 和 8797 的健康端点。保留原进程，避免同时操作同一个会话。
4. 启动器在电脑默认浏览器打开配对页。普通入口使用 `http://127.0.0.1:8788/pair`，独立入口使用 `http://127.0.0.1:8798/pair`。由用户本人确认页眉显示 v1.9.0 和一次性连接码。确认「电脑已就绪」，选择可信网卡。安卓端扫码、粘贴连接码或从图片识别，核实目标后连接。新码最多十分钟，成功一次即失效。管理页会显示私密二维码，不要代为截图。
5. 跨网选「跨网直连」，需要把手机回传码交回同一个电脑配对页。需要地址映射时向用户说明 STUN 能看见网络地址。切网后可能需要再交换两次码。双方直连成功时，业务数据直接传输。
6. 中继默认关闭。只有用户选择自建且确认信任域名时，才按同目录的 `中继部署教程.html` 或[在线教程](https://github.com/1720491553-web/codex-mobile/blob/main/docs/relay.md)操作。部署前确认目标服务器、费用、端口和权限。双击 `relay-setup.cmd` 可安装或管理。导入配置后另生成含中继的码，手机端须单独确认。中继能读取转发的内容。切勿将模型 API 中转地址当作网络中继。

## 排障与恢复

- 查连接优先级、自动策略和端口时，读[连接架构](references/connection-architecture.md)。
- 查双向配对、有效期和撤销时，读[配对协议](references/webrtc-pairing-protocol.md)。
- 查切网、流式输出中断、重复提交或会话归属时，读[断线与任务恢复](references/reconnect-and-session-resume.md)。
- 用户描述连接失败或找不到文件时，先按[故障排查](references/troubleshooting.md)确定故障段。只询问必要的版本、网络类型和脱敏错误提示。

## 维护项目时

先读项目本地交接文档和仓库 `docs/build.md`。Android 使用原生 Java，保留透明图标、系统主题、分会话草稿、模型与思考强度。归档双向同步，只读任务不能发送。产物按会话和回合隔离。插件、技能、MCP 与联网搜索可加入草稿，执行情况以电脑端实际能力为准。

仅在单独目录、临时数据库、虚构任务和测试签名上做回归。设备巡检限于独立 QA 或 lab 包。正式版 `com.xiaoyu.codexmobile` 的版本是 1.9.0 / 12。用原证书签名，核验源码、包名、版本、证书与校验和。没有密钥时不得以测试包代替正式包。发布仅使用审核后的源码和白名单成品。

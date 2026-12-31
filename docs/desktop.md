# 电脑端安装、升级和卸载

[项目首页](../README.md) · [手机使用说明](guide.md) · [跨网配对](pairing.md) · [可选中继](relay.md) · [下载全部文件](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.10.0)

## 先选好电脑包

**通常选完整 Skill。** 如果希望在 Codex 的插件列表中管理它，就选本地插件版。两种包都包含同一套电脑桥接和中继助手，不要重复安装。手机另装[通用 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0.apk)或 [ARM64 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0-arm64-v8a.apk)。

| 电脑包 | 解压后能看到什么 | 安装后有什么变化 |
| --- | --- | --- |
| [完整 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-skill-v1.10.0.zip) | `CodexRemote-Skill` 中的 `install.cmd`、`start.cmd` 和 `codex-mobile` 目录 | 安装器将技能复制到 `%USERPROFILE%\.agents\skills\codex-mobile`，也能识别 `%CODEX_HOME%\skills\codex-mobile` 中已有的版本。未配置 `CODEX_HOME` 时，旧位置通常是 `%USERPROFILE%\.codex\skills\codex-mobile`。 |
| [Codex 本地插件](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-plugin-v1.10.0.zip) | `CodexRemote-Plugin` 中的两个入口、`.agents` 和 `plugins` | 通过 Codex CLI 注册本地插件源 `codex-remote-local`，安装并启用 `codex-mobile@codex-remote-local`。保留解压目录和隐藏文件，以便继续管理。 |
| [独立 Windows 桥接](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0-windows.zip) | `CodexRemote` 中的 `server.js` 和 `start.cmd` | 供单独维护服务的人直接启动。无需在 Codex 注册插件。 |

**只有 `SKILL.md` 能用吗？** 它描述如何启动、配对、排障，不能独立运行。完整的 Skill 还需要 `start.cjs`、`references` 和 `bridge`。插件额外包含 `.agents/plugins/marketplace.json`、`plugins/codex-mobile/.codex-plugin/plugin.json` 和独立安装清单。网页上的「Download ZIP」是源码，普通安装请下载上表中的发布附件。

## 第一次安装

![电脑安装到手机配对示意图](images/connect.png)

1. 使用日常运行 Codex 的 Windows x64 账户。准备能正常工作的 Codex 和支持内置 SQLite 的 [Node.js 24.x](https://nodejs.org/zh-cn/download)。模型服务沿用电脑原有的配置。插件版还需要支持本地插件的 Codex CLI。
2. 在资源管理器中右键 ZIP，选择「全部解压」。可以放在自己的文档目录下。不要从压缩包预览窗口直接运行脚本。打开最外层能看到 `安装说明.txt` 的文件夹。
3. **双击 `install.cmd`**。安装器会检查文件、运行环境和同名安装，看到「安装完成」才算成功。安装时不会启动桥接。若提示存在旧版、另一种电脑包或自定义内容，请保留原目录，按下方升级说明操作。
4. **双击 `start.cmd`** 并保持窗口打开。防火墙询问时只在信任的专用网络允许访问。浏览器会打开[本机配对页](http://127.0.0.1:8788/pair)。确认有「v1.10.0 · 一次性连接码」和「电脑已就绪」。初次使用，选「同一局域网」和正确的网卡。
5. 手机安装同版 APK。扫码、粘贴连接码或从图片识码，核对设备并连接。码最长有效十分钟，成功一次即失效。跨网直连还需要把[手机回传码](pairing.md)交给电脑。不要复制浏览器地址栏给手机。
6. 在手机右上角点头像，打开「连接设置」，打开「高级连接信息」。看到「消息流　实时推送」即可确认新桥接支持增量输出，无须为验证而发送任务。

<table><tr><td width="33%"><img src="images/welcome.png" alt="首次打开手机应用"></td><td width="33%"><img src="images/phonehelp.png" alt="手机内置的连接码获取帮助"></td><td width="33%"><img src="images/connection.png" alt="高级连接信息中显示消息流"></td></tr><tr><td>选择扫码或粘贴</td><td>找不到二维码时点帮助</td><td>检查实时推送</td></tr></table>

截图来自雷电 Android 14 独立测试包，地址与延迟为示例。请勿公开自己的二维码、设备信息或配置文件。

## 电脑插件能做什么

插件把连接和排障说明放进 Codex，提供完整的本地桥接、配对入口、WebRTC 直连、断线恢复及可选中继部署助手。可以在 Codex 中调用它检查电脑端环境、解释如何获取连接码、排查旧链接或了解连接策略。**安装插件后仍需手动运行启动器。** 保持桥接运行才能从手机使用。

手机可查看并继续会话、按会话同步模型和思考强度、归档、跟踪输出、上传附件，并在各条回复下预览和下载对应文件。使用自建中继请先[更新服务器](relay.md)，再升级电脑和手机，确认端到端加密状态。手机「更多」里列出的其他插件、技能和 MCP 由电脑端提供。点击「加入草稿」只会写入请求，需要你确认发送，执行能力由电脑端决定。[手机功能图解](guide.md)

## 保留旧任务并行升级

![保留旧桥接并使用独立端口的升级步骤](images/upgrade.png)

旧版跨网链接已停用。若手机提示「使用新版电脑生成一次性连接码」，请先确认电脑端也已更新。**不要覆盖正在运行的目录或删除 `state.json`，不要结束桌面 Codex 进程。**

| 启动入口 | 默认业务端口 | 仅在电脑打开的配对页 | 默认数据目录 |
| --- | --- | --- | --- |
| `start.cmd` | 8787 | [8788](http://127.0.0.1:8788/pair) | `%LOCALAPPDATA%\CodexRemote\bridge` |
| `start-parallel.cmd` | 8797 | [8798](http://127.0.0.1:8798/pair) | `%LOCALAPPDATA%\CodexRemote\bridge-v2-parallel` |

- **旧任务不能中断**　完整解压新包，在新目录双击 `start-parallel.cmd`。即使安装器因旧目录而保留原安装，这个入口也能独立启动。用 **8798** 页面的新码配对。两份桥接仍能访问同一个 Codex，避免同时操作同一条会话。以后继续用同一入口，两个数据目录的配对各自独立。
- **已有旧 Skill**　等旧任务完成、确认可中断后，在自己启动的桥接窗口按 Ctrl+C。备份旧技能、工作区配置和数据，将旧技能目录移到技能搜索路径之外，再用新目录中的 `install.cmd` 安装。自定义启动参数请按需逐项迁移。不要把旧代码拷回新目录。
- **两组端口都在运行旧版**　可以打开新解压的 Skill 根目录，在 PowerShell 里用下列独立配置运行 `start.cmd`。先确认两个端口空闲，数据目录为新建的专用目录。以后启动这个实例仍用同一组配置。配对页改为 [8808](http://127.0.0.1:8808/pair)，首次需要重新配对。不要把此配置传给会自行固定端口的 `start-parallel.cmd`。

```powershell
$env:CODEX_MOBILE_PORT='8807'
$env:CODEX_MOBILE_PAIR_PORT='8808'
$env:CODEX_MOBILE_DATA=Join-Path $env:LOCALAPPDATA 'CodexRemote\bridge-v110'
.\start.cmd
```

- **已有同名插件或要改装另一种电脑包**　先核对来源，保留原插件源。待任务结束后按下节卸载旧的那一种，再安装所选版本。不要直接覆盖插件缓存。
- **手机已经有旧版**　选择覆盖更新，保留应用数据。用对应电脑入口生成新码重新连接。安装后出现「兼容模式」时，请核对正在运行的桥接，检查是否还在连接旧进程。若显示「旧中继 · 未端到端加密」，请按中继教程更新服务器并重新配对。

## 检查安装与卸载

在解压目录打开 PowerShell，依次执行即可自检。这些命令不发送任务，也不启动服务。独立桥接包没有安装器，可跳过第一行。

```powershell
.\install.cmd -Check
.\start.cmd -Check
.\start-parallel.cmd -Check
```

插件用户可运行 `codex plugin list -m codex-remote-local --json`，在本机确认 `codex-mobile@codex-remote-local` 已安装并启用。找不到 `codex.exe` 时，在当前 PowerShell 将 `$env:CODEX_MOBILE_BIN` 指向本机实际的可执行文件，再在同一窗口运行 `.\install.cmd`。如果 CLI 不支持插件，改用完整 Skill。

**停用或卸载前**　如不再信任已配对的手机，先在电脑本机配对页撤销对应设备。确认自己的任务已结束，退出自己启动的桥接。若不再需要中继，按[中继停用说明](relay.md)分别断开电脑、手机和服务器。

- Skill 版可将已安装的 `codex-mobile` 文件夹移到技能目录以外并妥善保管。仅停用时无需删除数据。
- 插件版在 PowerShell 运行 `codex plugin remove codex-mobile@codex-remote-local`，再用上面的 list 命令确认。移除插件后本地插件源仍可保留。若要一并移除，先确认该源仅供本项目使用，按 `codex plugin marketplace --help` 中对应版本的说明移除 `codex-remote-local`，再整理解压目录。
- 独立版保留原数据目录和配置，移开程序目录前确认数据不在其中。手机卸载会丢失本地草稿和配对信息，电脑上的设备授权还需单独撤销。

[更多排障办法](../skills/codex-mobile/references/troubleshooting.md) · [实时同步实测](release-1.10.0.md) · [校验文件](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/SHA256SUMS.txt)

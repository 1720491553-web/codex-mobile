<p align="center"><img src="codex-cloud.png" width="88" alt="Codex 远程的透明云朵图标"></p>
<h1 align="center">Codex 远程</h1>
<p align="center">在安卓手机上接着电脑里的 Codex 会话工作，实时看进度，直接下载生成的文件。</p>
<p align="center"><strong>v1.8.0</strong> · Android 8.0+ · Windows · <a href="LICENSE">MIT 开源</a></p>
<p align="center"><a href="https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk"><strong>手机下载 APK · 384 KiB</strong></a>　·　<a href="https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip"><strong>电脑下载 Skill · 含桥接</strong></a>　·　<a href="docs/guide.md"><strong>中文图文教程</strong></a></p>

## 一个 Skill，一个小 APK

电脑已经装好并登录 Codex？把 **Skill** 解压到电脑，双击 `start.cmd`。手机安装 **约 384 KiB** 的原生 APK，扫码就能连接。电脑端会寻找可用的 Node.js，缺少内置 SQLite 时需安装 Node.js 24.x。无需在手机上安装开发环境，也不用把项目复制到手机。

![雷电模拟器中的深色首页、会话和文件下载、浅色设置](docs/images/overview.png)

> 截图来自雷电 Android 14 独立离线包，使用虚构数据。社区独立项目，与 OpenAI 无官方隶属关系。

## 电脑在家，手机在身边

### 同一局域网，手机直连电脑

手机连 Wi-Fi，电脑连同一路由器的 Wi-Fi 或网线。请求、文件和进度直接在两台设备之间传输，项目方不设中转平台。局域网默认使用 HTTP，请选择可信网络。

### 外出用 4G、5G 或其他 Wi-Fi，无需自备公网 IP 或租服务器

电脑可主动连到可信的 HTTPS 反向隧道服务，手机通过隧道地址访问电脑。也可以用已配置好的专用网络。跨网能否连接取决于网络可达性和所选服务。[查看跨网设置](docs/guide.md#跨网络连接)

| 连接方式 | 数据经过哪里 | 使用前要知道 |
| --- | --- | --- |
| 局域网直连 | 手机 ↔ 电脑 | 默认方式，设备需能互访 |
| 专用网络 | 手机 ↔ 所选网络 ↔ 电脑 | 是否中继取决于网络配置 |
| HTTPS 反向隧道 | 手机 ↔ 隧道提供方 ↔ 电脑 | 默认关闭。选用 Serveo 等服务会经过第三方，终止 HTTPS 的服务方可能接触内容和凭证 |

### 电脑实时推送，手机随时查看

手机建立连接后，电脑通过 SSE 持续推送增量回复、命令和工具进度。任务在电脑上执行，电脑需要保持运行。这里描述的是手机与电脑之间的连接，Codex 模型和外部工具仍会访问相应服务。

## 第一次使用

1. **电脑端**　完整解压[电脑端 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip)，把其中的 `codex-mobile` 文件夹放入 `%USERPROFILE%\.codex\skills\`。双击文件夹内的 `start.cmd`，保留窗口。已有同名技能时请先保留本地配置。
2. **配对页**　在电脑浏览器打开[本机配对页](http://127.0.0.1:8788/pair)，选择手机能访问的网卡。
3. **手机端**　安装[正式 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk)，打开「Codex 远程」扫码，也可以粘贴配对链接或从图片识码。同签名 v1.6.2 可直接更新。

**二维码和配对链接能授予电脑操作权限。** 请勿分享、公开截图或将 8787、8788 端口直接暴露到公网。[完整安装步骤与故障排查](docs/guide.md)

## 手机上能做什么

| 想做的事 | 在手机上怎么操作 |
| --- | --- |
| 接着电脑上的工作 | 从左侧栏按标题或项目名查找会话。长按可重命名、归档或取消归档。归档会话只读，归档状态双向同步。 |
| 给不同对话选模型 | 点顶部模型区域，用滑条选择思考强度，确认「当前对话」或「新对话的默认设置」再同步。电脑端的修改也会同步回来。 |
| 跟踪长任务 | 查看增量回复、命令和工具进度，跳回最新消息。回答可复制、引用、分享或用系统语音朗读。 |
| 发文件或语音 | 输入框左边的「＋」支持拍照、多选照片和文件。语音转文字后可继续编辑。草稿和附件按对话分开。 |
| 拿到交付文件 | 在「最终产物」卡片直接下载本轮文件。资料库可按图片、文档和产物筛选，支持图片和文本预览。 |
| 调用电脑上的工具 | 从「更多」查看插件、技能和 MCP 服务，搜索工具、读说明，点「加入草稿」后补充任务。联网搜索也可以加入请求。 |
| 调整常用入口 | 长按「更多」里的工具可固定到底栏，最多两个。设置支持浅色、深色、跟随系统、自定义称呼及工作区。 |

**工具的执行条件**　加入草稿后由你确认发送。能否执行取决于电脑端启用的插件、服务、账号授权和网络权限。发送真实任务会使用电脑端账号的可用额度。

## 功能对应的源码

| 功能 | 主要实现 |
| --- | --- |
| 原生聊天、主题、模型滑条和流式显示 | [MainActivity.java](android/java/com/xiaoyu/codexmobile/MainActivity.java) · [系统栏](android/java/com/xiaoyu/codexmobile/SystemBars.java) |
| 独立模型、思考强度、双向归档 | [会话存储](lib/thread-store.js) · [桥接与 SSE](server.js) |
| 电脑启动、局域网与可选隧道 | [Skill 启动器](skills/codex-mobile/start.cjs) · [地址配置](lib/config.js) · [可选隧道脚本](remote-tunnel.ps1) |
| 扫码、粘贴和相册识码 | [电脑配对页](pair.html) · [手机配对页](android/java/com/xiaoyu/codexmobile/PairingActivity.java) · [识码](android/java/com/xiaoyu/codexmobile/PairingQr.java) |
| 附件与预览 | [文件读取](android/java/com/xiaoyu/codexmobile/FileContent.java) · [拍照临时文件](android/java/com/xiaoyu/codexmobile/CaptureProvider.java) |
| 透明云朵图标 | [启动图标](android/res/mipmap-xxxhdpi/ic_launcher.png) · [云朵原图](codex-cloud.png) |

## 下载与帮助

- [中文图文教程](docs/guide.md)涵盖从安装、配对到下载第一个文件的完整流程。[免扫码说明](docs/pairing.md)适用于没有相机的手机或模拟器。
- [完整发布页](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.8.0)提供 APK、内含桥接的 Skill 和[独立桥接包](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-Bridge-v1.8.0.zip)。后者供已有部署流程的用户选用，电脑端二选一即可。[阅读 SKILL.md](skills/codex-mobile/SKILL.md)
- [SHA256 校验清单](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/SHA256SUMS.txt)可核对下载文件。安装包名为 `com.xiaoyu.codexmobile`，版本号为 11。
- [构建、测试与源码目录](docs/build.md)列出依赖、编译命令、隔离测试和签名说明。

## 使用前请了解

桥接服务有权查看会话、读取项目文件、写入工作区并更新本机 Codex 的会话数据库和默认设置。建议使用单独的工作区，备份重要项目及本机配置，避免把私人目录设为工作区。桌面端数据格式变化可能影响同步。请勿对公网直接开放 8787 或 8788 端口。

本项目自有代码采用 [MIT 许可证](LICENSE)，可商用、修改和分发，请保留版权及许可声明。[第三方组件与许可](THIRD_PARTY_NOTICES.md)另列。

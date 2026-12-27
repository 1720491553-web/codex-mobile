<p align="center"><img src="codex-cloud.png" width="88" alt="Codex 远程的透明云朵图标"></p>
<h1 align="center">Codex 远程</h1>
<p align="center">用安卓手机接着电脑上的 Codex 会话工作，查看实时进度，把生成的文件下载到手机。</p>
<p align="center"><strong>v1.8.0</strong> · 原生 Android 8.0+ · Windows 电脑端 · <a href="LICENSE">MIT 开源</a></p>
<p align="center"><a href="https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk"><strong>下载安卓 APK</strong></a>　·　<a href="https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-Bridge-v1.8.0.zip"><strong>下载电脑端</strong></a>　·　<a href="docs/guide.md"><strong>中文图文教程</strong></a>　·　<a href="https://github.com/1720491553-web/codex-mobile/releases/tag/v1.8.0">全部发布文件</a></p>

![雷电模拟器中的深色首页、会话和文件下载、浅色设置](docs/images/overview.png)

> 图片来自雷电模拟器 Android 14 上的独立离线包。会话、模型和工具均为演示数据。本项目由社区独立开发，与 OpenAI 无官方隶属关系。

## 第一次使用

手机运行原生 Java 客户端，电脑运行一个本地桥接服务。任务仍在电脑上执行，需要让电脑保持开机、联网并登录 Codex。手机只需安装 APK，电脑无需安装 Android 开发工具。

1. **在电脑上准备环境。** 确认 Codex 可用，安装支持内置 SQLite 的 Node.js，建议使用本项目实测的 24.x。下载并完整解压[电脑端压缩包](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-Bridge-v1.8.0.zip)。
2. **在电脑上启动。** 打开包含 `server.js` 的文件夹，在地址栏输入 `powershell` 并回车，运行下方命令。看到配对地址后保留这个窗口。
3. **在电脑上打开[本机配对页](http://127.0.0.1:8788/pair)。** 手机和电脑先连同一个可信 Wi-Fi，选中手机能访问的电脑网卡。
4. **在手机上安装[正式 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk)。** 打开「Codex 远程」扫码。相机不可用时，可点「粘贴配对链接」或「从图片识别二维码」。已安装同签名 v1.6.2 的用户直接选择「更新」，保留原有应用数据。

```powershell
node server.js
```

**配对码和链接赋予远程操作电脑的权限。** 不要发给他人，也不要贴进反馈截图。局域网连接使用 HTTP。跨网络时建议使用自己信任的专用网络或 HTTPS 隧道，公网隧道默认关闭。详见[连接与排查](docs/guide.md#连接电脑)。

## 可以做什么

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

## 下载与帮助

- [中文图文教程](docs/guide.md)涵盖从安装、配对到下载第一个文件的完整流程。[免扫码说明](docs/pairing.md)适用于没有相机的手机或模拟器。
- [可选的 Codex 技能包](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip)提供部署、排查和维护指引。[查看 SKILL.md](skills/codex-mobile/SKILL.md)。日常使用只需要手机端和电脑端。
- [SHA256 校验清单](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/SHA256SUMS.txt)可核对下载文件。安装包名为 `com.xiaoyu.codexmobile`，版本号为 11。
- [构建、测试与源码目录](docs/build.md)列出依赖、编译命令、隔离测试和签名说明。

## 使用前请了解

桥接服务有权查看会话、读取项目文件、写入工作区并更新本机 Codex 的会话数据库和默认设置。建议使用单独的工作区，备份重要项目及本机配置，避免把私人目录设为工作区。桌面端数据格式变化可能影响同步。请勿对公网直接开放 8787 或 8788 端口。

本项目自有代码采用 [MIT 许可证](LICENSE)，可商用、修改和分发，请保留版权及许可声明。[第三方组件与许可](THIRD_PARTY_NOTICES.md)另列。

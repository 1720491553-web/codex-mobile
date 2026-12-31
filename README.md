**简体中文** · [English](README.en.md) · [日本語](README.ja.md)

<p align="center"><img src="codex-cloud.png" width="82" alt="Codex 远程透明云朵图标"></p>
<h1 align="center">Codex 远程</h1>
<p align="center">在安卓手机上继续电脑里的 Codex 会话，看任务进度，补充要求，下载生成的文件。</p>
<p align="center"><strong>v1.10.0</strong> · 轻量原生 Android · 局域网直连 · WebRTC 跨网直连 · 可选端到端加密中继</p>
<p align="center"><a href="https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0.apk"><strong>手机通用版 · 约 14 MB</strong></a>　·　<a href="https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-skill-v1.10.0.zip"><strong>电脑完整 Skill</strong></a>　·　<a href="https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-plugin-v1.10.0.zip"><strong>电脑插件包</strong></a>　·　<a href="docs/desktop.md"><strong>安装图解</strong></a></p>

**电脑上已经能用 Codex，手机上缺一个远程入口？** 如果你在中国大陆或其他地区，平时在电脑上用自定义 API、兼容的模型中转服务，或者只是想在离开电脑时查看进度，可以把手机直接配到自己的电脑。手机无需另外登录 ChatGPT，也不用再填写模型密钥。模型范围、额度和费用沿用电脑端配置。本项目不提供模型、账号或额度。

> [!IMPORTANT]
> **v1.10.0 加密自建中继，文件跟着回复走。** v1.9.0 的中继能解密两段 TLS 之间的业务内容。新版默认由手机和电脑加解密，服务器只转发密文和必要的路由信息。继续提问后，文件留在生成它的回复下面。详见[本次变化](docs/release-1.10.0.md)和[模块报告](docs/implementation-1.10.0.md)。
>
> v1.8.0 的旧跨局域网连接已不可用。请同时更新手机和电脑，用新版电脑生成新码。使用中继还须先[升级服务器](docs/relay.md)。旧任务仍在运行时，按[并行升级步骤](docs/desktop.md#保留旧任务并行升级)操作。

![按回复显示文件、核对中继域名和端到端加密连接状态](docs/images/overview.png)

## 下载与安装

手机装一个 APK，电脑选一个包。**第一次用，建议下载通用 APK 和完整 Skill。**

| 设备 | 下载 | 怎么选 |
| --- | --- | --- |
| Android 8.0 及以上 | [通用 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0.apk) · [ARM64 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0-arm64-v8a.apk) | 通用版支持四种架构，适合模拟器和不确定型号的设备。64 位 ARM 手机可选约 4 MB 的精简包，功能相同。 |
| Windows x64 | [完整 Skill ZIP](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-skill-v1.10.0.zip) | 包含桥接、运行依赖、启动器、技能说明和中继部署助手。单独一个 `SKILL.md` 无法连接手机。 |
| Windows x64 | [Codex 本地插件 ZIP](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-plugin-v1.10.0.zip) | 希望在插件列表管理时选这个。包含本地插件源、插件清单和完整 Skill。需要支持本地插件的 Codex CLI。 |

1. **电脑**　准备可用的 Codex 和 Node.js 24.x。将所选电脑包完整解压至固定文件夹，双击 `install.cmd`。出现「安装完成」后双击 `start.cmd`，保持窗口打开。插件用户请保留解压目录。
2. **浏览器**　检查自动打开的电脑页面显示「v1.10.0 · 一次性连接码」和「电脑已就绪」。首次建议选「同一局域网」，再选手机可以访问的网卡。
3. **手机**　扫码、粘贴连接码或从图片识码。核对电脑地址后连接。在「头像 → 连接设置 → 高级连接信息」查看消息流是否为「实时推送」。

![Windows 安装与手机首次配对流程](docs/images/connect.png)

[电脑端安装、升级与卸载](docs/desktop.md) · [手机图文教程](docs/guide.md) · [免扫码和跨网配对](docs/pairing.md) · [全部附件与校验值](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.10.0)

## 连接方式怎么选

| 当前网络 | 选择 | 需要知道的事 |
| --- | --- | --- |
| 同一可信 Wi-Fi 或路由器 | 局域网直连 | 电脑也可接网线。手机与电脑直接通信，局域网默认使用 HTTP。 |
| 外出使用 4G、5G 或其他 Wi-Fi | [WebRTC 跨网直连](docs/pairing.md) | 电脑出码，手机回传，电脑确认。家里无需固定公网 IP 或自建服务器。默认没有外部 STUN 地址。手动配置后，查询服务可见网络地址，直连成功后会话和文件在两端传输。部分运营商、NAT 和防火墙会阻止直连。 |
| 直连不稳定，或外出时无法操作电脑 | [可选自建 HTTPS 中继](docs/relay.md) | 需预先在自己的 Linux 服务器部署。电脑主动建立 WSS 连接，手机核对域名并授权。新版使用端到端加密 v1。仅手动启用的旧协议允许服务器读取内容。 |

自动模式优先局域网，其次尝试可用的 WebRTC。**中继默认关闭**，启用后可协助协商，也能在直连失败时转发数据。切换网络后可能要重新交换双向码。电脑须保持开机、联网并运行桥接。模型 API 中转负责电脑访问模型，与手机和电脑之间的网络中继用途不同。

**部署中继**　双击包内的 `relay-setup.cmd`，选 1，按提示填写自己的服务器和域名。导入生成的配置后重新配对。[Windows 部署助手](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-Relay-v1.10.0.zip) · [Linux 单文件脚本](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-Relay-v1.10.0.sh) · [图文教程](docs/relay.md) · [离线教程](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-Relay-Guide-v1.10.0.html)

## 实时看进度，也能拿到文件

- **电脑发起的任务**　打开对应会话后，桥接只读跟踪已保存的新进度。**手机发起的任务**　电脑收到新增内容就推送，前台消息流停顿时按进度补收，跳过重复内容。断线后先查任务状态，避免重复提交。
- **会话和模型**　按项目或标题搜索，重命名、归档和取消归档。每条会话独立选择模型与思考强度，和归档状态一起双向同步。归档与电脑占用的会话只读。
- **输入和阅读**　草稿、附件按会话分开。支持拍照、多选文件、系统语音输入、复制、引用、分享和朗读。支持深色、浅色和跟随系统，常用入口可固定到底栏。
- **资料库和产物**　按图片、文档和产物筛选，预览图片和文本，从生成文件的那条助手回复下方预览或下载。归档和重连保留归属，无法定位的历史文件单独列出。
- **插件、技能和 MCP**　搜索电脑已有的工具，查看说明，加入草稿后由你确认发送。联网搜索也可加入请求。实际执行依赖电脑端的配置、授权和网络。

<table><tr><td width="33%"><img src="docs/images/chat.png" alt="对话与本轮产物"></td><td width="33%"><img src="docs/images/tools.png" alt="搜索电脑端工具"></td><td width="33%"><img src="docs/images/library.png" alt="资料库筛选"></td></tr><tr><td align="center">对话与本轮产物</td><td align="center">查找电脑端工具</td><td align="center">资料库与预览</td></tr></table>

雷电 Android 14 隔离复测中，局域网、WebRTC 和端到端加密中继各完成 19 次画面更新，最长分别为 343、324 和 520 毫秒。计时从电脑端已有可读内容开始，包含手机绘制和回执。测试使用虚构数据及本机网络，不代表真实模型首字时间或公网时延。[实测数据和复现方法](docs/release-1.10.0.md)

## 使用边界与源码

**外部连接由用户配置。** 本项目的远程连接组件默认不主动访问外部服务器，没有预设的公共中继或 STUN 地址。使用跨网地址查询前，请在[电脑上手动指定 STUN](docs/pairing.md)。导入中继配置后才能连接，勾选记住时可自动重连。电脑端 Codex、模型服务、插件、操作系统服务和用户主动执行的安装部署有各自的网络行为。

中继仍可见两端 IP、流量、时间和路由信息。局域网默认是 HTTP。若只想走加密中继，请选「仅中继」，确认状态为「已连接 · 端到端加密中继」。详见[安全说明与免责声明](SECURITY.md)。

配对能授予手机读写工作区和操作电脑会话的能力。请只连接可信设备，选用专门的工作区并保留备份。勿公开配对码、配置和日志，勿将桥接或管理端口直接暴露到公网。丢失手机时在电脑配对页撤销设备。

[Android 原生界面](android/java/com/xiaoyu/codexmobile/MainActivity.java) · [电脑桥接](server.js) · [同步机制](desktop/connection/desktop-follow.js) · [构建](docs/build.md) · [隔离测试](tests/README.md) · [SHA256](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/SHA256SUMS.txt)

独立社区项目，与 OpenAI 无官方隶属关系。v1.9.0 起自有源码公开，采用 [MIT + NO CLAUDE（MITNC-1.0）](LICENSE)，普通用户可按协议使用、修改、再分发和商用。Anthropic、Claude 及协议定义的关联方和系统不获授权，禁止其使用源码进行训练、蒸馏或评估。源码公开可查验，软件按现状提供，无任何保证。请自行评估远程操作、服务费用和数据风险。已发布的 [v1.8.0 保留 MIT](licenses/v1.8.0-MIT.txt)。[第三方组件](THIRD_PARTY_NOTICES.md)各自遵循原许可。

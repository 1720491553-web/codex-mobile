# Codex 远程 v1.10.0 · 自建中继端到端加密，文件跟着回复走

**Android 1.10.0 / 13**　[通用 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0.apk) · [ARM64 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0-arm64-v8a.apk) · [完整 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-skill-v1.10.0.zip) · [本地插件](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-plugin-v1.10.0.zip) · [校验清单](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/SHA256SUMS.txt)

## 以前遇到的问题，这次怎么解决

**中继能读到内容。** v1.9.0 在手机到中继、电脑到中继之间分别使用 TLS，中继进程能读取业务请求头、路径、会话、命令结果、代码和文件。v1.10.0 在两段 TLS 内增加端到端加密。手机和电脑从配对材料派生独立的收发密钥，首次领取配对、后续请求、流式响应、文件上传下载都受保护。服务器仍能看到连接地址、时间、大小和路由信息，也能中断连接。

**旧文件总挂在最新消息下方。** 以前文件卡片集中显示在对话末尾，继续追问后很难看出是哪次生成的。现在安卓端和浏览器都把产物放在所属助手回复下方。比如第一轮生成报告、第二轮生成清单，两张卡片分别留在原回复下面。归档、只读跟踪、分页和断线补收都按同一规则处理。旧记录在同一回合中匹配，无法确定归属的文件单独显示，不归给最新回复。卡片指向工作区当前文件，没有自动保存旧版本副本。

![雷电 Android 14 中的文件位置、预览和加密中继状态，使用虚构数据](https://raw.githubusercontent.com/1720491553-web/codex-mobile/v1.10.0/docs/images/overview.png)

## 新增的保护与连接策略

- 电脑先验证整条加密请求，再访问本机桥接。响应按帧验证，遇到篡改、重复、顺序错误或缺少结束记录会中止。重连更换会话参数，旧密文失效。网络失败不会自动重发写请求。
- 有明确加密版本的中继使用 v1。协商失败不会自动回到旧协议。临时兼容需电脑端明确选择，手机端确认风险，界面标明「旧中继 · 未端到端加密」。旧协议下服务器仍能读取内容。电脑不会记住旧模式。
- 默认关闭中继和外部 STUN，移除了原有的公共 STUN 默认地址。跨网直连需要地址查询时，请先在电脑手动设置。用户选择记住的中继可自动重连。模型、工具和用户主动部署所需的网络访问沿用各自配置。
- 部署助手在升级时检查服务器是否声明支持加密协议 v1，检查失败会尝试恢复原服务。完整电脑包内有中继部署助手和离线图文指南。

## 怎样升级

1. **电脑**　Windows x64 上选择完整 Skill 或本地插件之一。全新安装时完整解压，双击 `install.cmd`，成功后运行 `start.cmd`。单个 SKILL.md 只包含说明。旧任务仍在运行时保留原进程和配对数据，按[并行升级图解](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/docs/desktop.md)启动新目录中的桥接。
2. **手机**　Android 8.0 及以上覆盖更新。通用版 14,562,512 字节，含四种架构。仅 ARM64 版本 4,244,419 字节，功能相同。两者沿用 v1.9.0 签名。请在电脑确认 v1.10.0 已就绪，手机扫码、粘贴或从图片识别一次性连接码。
3. **已使用自建中继的用户**　请先备份服务器并等现有任务结束。使用[Windows 部署助手](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-Relay-v1.10.0.zip)选「6 更新」，或在服务器运行 `sudo bash CodexRemote-Relay-v1.10.0.sh update`。检查健康页包含 `"e2e":[1]`，更新手机和电脑后导入配置，生成含中继的新码并重新配对。[完整部署与恢复教程](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/docs/relay.md)
4. **确认实际路径**　在手机「连接设置 → 连接策略」选「仅中继」，核对「已连接 · 端到端加密中继」。自动模式优先尝试局域网和 WebRTC，局域网仍是 HTTP。只使用直连的用户无需部署服务器。v1.8.0 的旧跨网链接仍然停用。

## 验证范围

- 51 项 Node 测试，含 11 MiB 文件加密往返、并发重放、旧协议拒绝、重连、撤销、归档、实时文件事件及部署恢复。Android 核心逻辑共 177 项检查，含 11 组 Java 与 Node 加密互操作。
- 雷电 Android 14 在隔离环境通过 LAN、WebRTC、Caddy HTTPS/WSS、加密和显式旧协议、断线重连、SSE 补收及 620,000 字节二进制文件测试。实际点击检查两轮卡片、预览、归档只读与中继授权提示。通用 APK 已从正式版 v1.9.0 覆盖安装，原证书、v2/v3 签名、安装后文件哈希、透明图标和对齐均已核对。

| 本机测试路径 | 画面更新 | 电脑任务最慢 | 手机任务正常增量最慢 | 模拟消息流暂停后补收 | 全组最慢 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 局域网 | 19 | 245 ms | 94 ms | 343 ms | 343 ms |
| WebRTC 直连 | 19 | 241 ms | 104 ms | 324 ms | 324 ms |
| 端到端加密中继 | 19 | 520 ms | 114 ms | 409 ms | 520 ms |

计时从电脑端已有新内容开始，包含手机绘制和回执。实验使用虚构数据、临时证书及本机网络。未调用真实模型，未部署公网 VPS，未验证跨运营商时延。网络质量探测的 30 秒周期不会限制消息刷新。

[模块与实现报告](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/docs/implementation-1.10.0.md) · [测试复现](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/tests/README.md) · [安全说明与免责声明](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/SECURITY.md)

自有源码公开可查验，普通用户可按 [MIT + NO CLAUDE](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/LICENSE) 使用、修改、商用和再分发。Anthropic、Claude 及许可定义的关联方和系统不获授权，禁止其使用项目源码训练、蒸馏或评估。保留历史 v1.8.0 MIT 及第三方许可。项目按现状提供，无任何保证。

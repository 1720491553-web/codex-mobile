# Codex 远程 v1.9.0 更新说明

[正式发布页](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.9.0) · [通用版 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-v1.9.0.apk) · [ARM64 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-v1.9.0-arm64-v8a.apk) · [完整 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/codex-mobile-skill-v1.9.0.zip) · [Codex 插件](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/codex-mobile-plugin-v1.9.0.zip) · [SHA256](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/SHA256SUMS.txt)

**请同时升级电脑端和手机端。** v1.8.0 的旧跨网连接已不可用。新版采用一次性连接码、WebRTC 双向配对和可选自建中继。手机提示旧版已停用时，先核对电脑上运行的桥接，再用新码配对。

## 最短安装路径

1. Windows x64 电脑准备可用的 Codex 与 Node.js 24.x。把完整 Skill 或插件 ZIP 解压到固定文件夹，选一种即可。单个 `SKILL.md` 不包含服务程序。
2. 双击 `install.cmd`，安装完成后双击 `start.cmd`，保留窗口。默认配对端口是 8788。旧任务还在运行时，使用新目录的 `start-parallel.cmd` 和 8798 配对页。请保留原数据和进程。
3. Android 8.0 以上安装同签名 APK，已有旧版时选更新。通用版 14,558,418 字节，含四种架构。仅 ARM64 的版本 4,240,325 字节。两个版本的功能相同。
4. 在电脑上确认页眉显示 v1.9.0 和一次性连接码。手机扫码、粘贴或从图片识别，跨网直连时还要把手机回传码交给电脑。高级连接信息中应有「实时推送」。

[安装和迁移详解](desktop.md) · [双向配对](pairing.md) · [手机使用图解](guide.md)

## 两条消息路径的变化

- **电脑发起**　查看对应会话时，桥接只读获取最近两轮的已保存变化，运行中约每 240 毫秒检查一次，空闲时也会复查。电脑仍在执行的任务在手机上保持只读。无法读取尚未保存的模型内容。
- **手机发起**　通过持续连接接收新增文字和进度。支持第一条直接到达的文本增量。生成中前台事件流静默约 360 毫秒会尝试按游标补收，延迟到达的同一事件会去重。断线后先确认任务状态。
- **长对话**　首屏先显示最近 64 条记录，减少打开长会话的等待。进度用时每半秒更新。30 秒的网络质量检查不控制消息刷新。

![雷电模拟器中的连接信息和生成状态](images/live.png)

### 从新增内容到手机画面需要多久

雷电 Android 14 的独立测试包共跑三轮，每轮三条连接路径，每条 19 次可见更新。**171 次均在 1 秒以内，最长 560 毫秒。** 前两轮使用模拟事件。下表是第三轮 57 次中的各项最大值，电脑任务使用独立 Codex 只读进程解析 500 轮虚构历史，手机任务使用模拟事件。每条路径还覆盖了延迟事件重叠。

| 本机实验路径 | 电脑发起 | 手机正常增量 | 故意暂停主消息流 1.45 秒后的补收 |
| --- | ---: | ---: | ---: |
| 局域网协议 | 213 毫秒 | 132 毫秒 | 348 毫秒 |
| WebRTC 数据通道 | 230 毫秒 | 134 毫秒 | 398 毫秒 |
| 本机 Caddy HTTPS 与 WSS 中继 | 206 毫秒 | 93 毫秒 | 349 毫秒 |

电脑写入测试记录或送出事件时开始计时。手机检查对应文字确实在可见的 Android 控件内，绘制时回传确认。计时包含回程。实验使用本机网络，未使用真实账号或提交模型任务。模型首次生成、电脑持久化之前的等待、外网、跨运营商和远程服务器时延均未计入。连接慢、模型暂时没有输出或手机退到后台都可能增加等待。[测试复现方法](../tests/README.md)

## 跨网与电脑包

- 自动策略依次尝试局域网、可用的 WebRTC 和已允许的中继。4G、5G 和其他 Wi-Fi 可以尝试 WebRTC。STUN 可以看到网络地址。运营商、路由器和防火墙可能阻止直连，切网后可能需要重新交换代码。
- 自建中继默认关闭。需要时双击 `relay-setup.cmd`，选 1，安装后在电脑本机导入配置并重新配对。服务器可以看到转发内容，请选择自己控制且信任的服务器。[中继图文说明](relay.md) · [Windows 助手](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-Relay-v1.9.0.zip) · [Linux 单脚本](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-Relay-v1.9.0.sh) · [离线教程](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-Relay-Guide-v1.9.0.html)
- 完整 Skill、插件和[独立桥接](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-v1.9.0-windows.zip)均带运行文件和自检入口。插件版可以通过本地插件源安装和管理。手机里的工具与联网请求先加入草稿，执行能力由电脑决定。

## 版本核对

原生 Android 包名 `com.xiaoyu.codexmobile`，版本 1.9.0，版本号 12。最低 API 26，目标 API 34。保留透明云朵图标。两种 APK 都沿用原发布证书，SHA256 为 `6840d6d5fbf868292d812c756d5852276aa32b6b25dba4fbb0145ab4702700a1`。通用版已在雷电覆盖安装，ARM64 版完成签名和内容核验。

本版自有代码使用 [MIT + NO CLAUDE](../LICENSE)，保留 [v1.8.0 MIT 许可](../licenses/v1.8.0-MIT.txt)和[第三方声明](../THIRD_PARTY_NOTICES.md)。

# v1.10.0 / 13 改动与代码位置

[版本说明](release-1.10.0.md) · [安全边界](../SECURITY.md) · [复测步骤](../tests/README.md) · [部署中继](relay.md)

## 1. 自建中继的端到端加密

以往 HTTPS 在中继终止，再从中继用 WSS 向电脑传输，业务数据对中继进程可见。现在两端在 TLS 内另加一层 CRE1 信封。服务器只需处理外层入口认证、连接、长度和密文。设备身份验证和业务路由检查仍在电脑上执行。

```text
手机 Android                    自建服务器                      电脑 Windows
    │   HTTPS 会话参数请求           │    WSS 加密控制连接 ← 电脑主动建立   │
    │ ← CRE1 和本次连接的随机值      │ ← 版本与本次连接的随机值            │
    │ → 固定入口 POST 密文          │ → 通知请求编号                     │
    │                              │ ← 电脑按编号建立独立 WSS            │
    │                              │ → 转交密文 → 验证请求 → 本机桥接     │
    │ ← 逐帧认证并读取              │ ← 密文响应头、分块内容、结束记录     │
```

| 模块 | 主要代码和职责 |
| --- | --- |
| 协议常量与中继 | [shared/relay-protocol.js](../shared/relay-protocol.js) 约定协议版本、固定路由、64 KiB 帧上限及请求限制。[relay/server.js](../relay/server.js) 区分加密和显式兼容控制连接，分配流，转发密文并处理背压。每台服务器限一个电脑控制连接、16 个并发流。[Caddyfile](../relay/Caddyfile) 开放指定入口，管理页只在电脑回环端口。 |
| 电脑端 | [connection-manager.js](../desktop/connection/connection-manager.js) 在连接码中区分加密与旧协议字段。[relay-client.js](../desktop/connection/relay-client.js) 主动建立 WSS，按连接轮换随机值和重放记录，校验请求后才访问本机，断开和撤销时回收流。[relay-e2e.js](../desktop/connection/relay-e2e.js) 负责材料选择、密钥派生、完整认证、重放检查及响应封装。 |
| Android 端 | [PairingCode.java](../android/java/com/xiaoyu/codexmobile/PairingCode.java) 解析连接码和版本。[DeviceProfile.java](../android/java/com/xiaoyu/codexmobile/DeviceProfile.java) 保存选择，未声明版本的历史设备默认尝试加密。[HttpTransport.java](../android/java/com/xiaoyu/codexmobile/HttpTransport.java) 处理会话参数、首次领取、设备验证和后续请求。[RelayEnvelope.java](../android/java/com/xiaoyu/codexmobile/RelayEnvelope.java) 使用 Android JCA 加密请求并逐帧验证响应。 |
| 版本确认与授权 | 电脑的 [pair.html](../pair.html) 和 [pairing-ui.js](../desktop/connection/pairing-ui.js) 显示加密状态，未知版本禁用中继出码。手机的 [PairingActivity.java](../android/java/com/xiaoyu/codexmobile/PairingActivity.java)、[ConnectionManager.java](../android/java/com/xiaoyu/codexmobile/ConnectionManager.java) 和 [MainActivity.java](../android/java/com/xiaoyu/codexmobile/MainActivity.java) 展示授权风险、实际路径及失败原因。 |
| 部署与分发 | [deploy-relay.sh](../scripts/deploy-relay.sh) 更新时检查健康页的 E2E v1 能力，失败时尝试恢复。[relay-setup.cjs](../scripts/relay-setup.cjs) 和 [relay-guide.js](../desktop/connection/relay-guide.js) 提供 Windows 助手与离线教程。[package-release.py](../scripts/package-release.py) 仅将指定模块和依赖装入分发包。 |

### CRE1 数据流

- 电脑在 `/relay/host/e2e/v1` 上注册。手机在 `/relay/e2e/v1/session` 读取 4 字节标记和 32 字节会话随机值，使用 `/relay/e2e/v1` 传输二进制信封。每个请求通过单独的 WSS 数据流转发。健康页的能力声明只供部署核验，不能代替两端验证。
- 首次领取使用一次性配对材料，随后使用两端保存的设备材料。请求前缀由协议标记、随机请求标识和随请求变化的 HMAC 选择值组成。HKDF-SHA256 同时绑定会话随机值、前缀和方向。请求使用独立密钥加密一次，响应使用另一把密钥与递增序号。两端使用 AES-256-GCM 和 128 位认证标签。
- 请求明文包含元数据长度、方法、路径、允许的头、时间、正文长度和正文。桌面端对有上限的上传整体验证，再交给回环桥接。电脑不会把未认证的分块直接写入业务接口。响应首帧包含状态、类型和长度，后续数据帧与结束帧均绑定前缀、帧长度和顺序。文件逐块传输，SSE 无需等待整个响应结束。
- 旧模式必须单独确认。电脑不会记住旧模式，手机会标记未端到端加密。旧服务器不能通过返回旧就绪消息让新连接自动改走旧协议。LAN 沿用原 HTTP，WebRTC 沿用原数据通道。中继仍能看到地址、大小与时序，不能保证可用性。详见[安全说明](../SECURITY.md)。

## 2. 将产物放回所属回复

| 模块 | 主要代码和职责 |
| --- | --- |
| 归属规则 | [lib/artifacts.js](../lib/artifacts.js) 按回合索引助手消息，根据已存归属、文件变化时的消息顺序与显式编号决定归属。累计 diff 重报未改动的文件时保留先前标记。 |
| 历史和实时同步 | [server.js](../server.js) 在每个会话的运行状态里分别维护文件、回合与消息索引。处理增量、文件变更、完成和电脑只读尾部更新，写入每个回合的文件记录。快照与文件事件携带回合、消息编号和原数组位置。 |
| 原生显示 | [ArtifactIndex.java](../android/java/com/xiaoyu/codexmobile/ArtifactIndex.java) 在完整消息序列中定位文件组。[MainActivity.java](../android/java/com/xiaoyu/codexmobile/MainActivity.java) 在可见回复后插入卡片，区分进行中与已完成，按回合和消息编号更新流式文字。归档使用同一套只读列表。 |
| 浏览器与下载 | [index.html](../index.html) 的 `artifactRows` 将文件放在对应消息之后。分组保留原始下载索引，进行中图片额外携带 `liveId`，防止列表重排后读取同一位置上的其他文件。媒体请求也携带回合编号。 |

记录仍使用 `threadFiles[threadId][turnId]`，文件增加 `assistantMessageId`。分组不重排文件数组。不同回合复用相同消息编号、迟到的旧回合事件、归档和重连都不能将旧卡片算到最新回合。只有文件变更事件而没有 diff 时，优先使用本回合事件，避免把共享工作区中的其他改动一起列入。

历史记录没有消息编号时，优先结合当时的文件变更顺序，再尝试同回合唯一的最终回复或唯一助手回复。明确指向已不存在的消息或无法可靠匹配时，显示在「未关联的历史文件」中。没有逐轮证据的旧文件无法凭空恢复。只有工作区前后快照可用时，其他程序同时写入仍可能影响识别。卡片引用当前磁盘文件，不保存历史副本。

## 3. 验证对应关系

| 关注点 | 测试入口 |
| --- | --- |
| 首次领取、设备验证、加密上传下载、SSE、篡改、并发重放、重连与版本拒绝 | [relay-e2e.test.js](../tests/relay-e2e.test.js) · [旧协议](../tests/relay.test.js) · [配对页](../tests/pair-page.test.js) |
| Java 和 Node 双向互通、分块、乱序、缺失与截断 | [run-relay.js](../tests/android/run-relay.js) · [RelayChecks.java](../tests/android/RelayChecks.java) |
| 旧文件、相同消息编号、累计 diff、删除与改名、只读跟踪、归档、浏览器和下载 | [artifacts.test.js](../tests/artifacts.test.js) · [ArtifactChecks.java](../tests/android/ArtifactChecks.java) |
| 雷电隔离预览、传输与逐帧绘制 | [OfflineScreens.java.inc](../tests/android/OfflineScreens.java.inc) · [TransportSmoke.java.inc](../tests/android/TransportSmoke.java.inc) · [LiveDraw.java.inc](../tests/android/LiveDraw.java.inc) |
| 部署恢复、安装完整性与项目许可 | [安装器测试](../tests/installer.test.js) · [启动器](../tests/launcher.test.js) · [许可校验](../scripts/check-license.cjs) |

版本号由 [AndroidManifest.xml](../android/AndroidManifest.xml)、[电脑端包](../package.json)、[中继包](../relay/package.json)、[插件清单](../scripts/plugin.json)和[完整 Skill](../skills/codex-mobile/SKILL.md)共同标明。项目使用 [MIT + NO CLAUDE](../LICENSE)，保留 v1.8.0 与第三方许可。

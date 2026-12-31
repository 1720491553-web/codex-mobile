# 第三方组件和源码

自 v1.9.0 起，本项目新增和修改的自有代码使用 [MIT + NO CLAUDE 1.0](LICENSE)。[v1.8.0 的 MIT 声明](licenses/v1.8.0-MIT.txt)适用于先前依该许可提供的代码。第三方组件按各自的许可分发。以下链接列出发布包所用的版本、上游源码和随附声明。

| 组件 | 用途 | 许可与来源 |
| --- | --- | --- |
| QR Code Generator for JavaScript | 在电脑本机生成二维码 | [MIT](licenses/qrcode-MIT.txt) · [原作者声明与源码](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/qrcode.js) |
| ZXing Core 3.5.3 | 安卓相机扫码和图片识别 | [Apache 2.0](licenses/Apache-2.0.txt) · [源码](https://github.com/zxing/zxing/tree/zxing-3.5.3) |
| WebRTC Android prefixed stripped 150.7871.10 | 安卓原生 WebRTC 数据通道 | [发行封装许可](licenses/webrtc-sdk-MIT.txt) · [WebRTC 和第三方完整声明](licenses/WebRTC-notices.txt) · [发行项目](https://github.com/webrtc-sdk/android) |
| jsQR 1.4.0 | 电脑识别手机回传码 | [Apache 2.0](licenses/jsQR-Apache-2.0.txt) · [源码](https://github.com/cozmo/jsQR) |
| ws 8.23.4 | 电脑和可选中继的 WebSocket 通信 | [MIT](licenses/ws-MIT.txt) · [源码](https://github.com/websockets/ws/tree/8.23.4) |
| node-datachannel 0.33.7 与 Windows x64 预编译模块 | 电脑原生 WebRTC 通信 | [MPL 2.0](licenses/MPL-2.0.txt) · [源码](https://github.com/murat-dogan/node-datachannel/tree/v0.33.7) · [npm 源码包](https://registry.npmjs.org/node-datachannel/-/node-datachannel-0.33.7.tgz) |
| libdatachannel 0.24.6 | Windows 原生传输库 | [MPL 2.0](licenses/MPL-2.0.txt) · [源码与构建文件](https://github.com/paullouisageneau/libdatachannel/tree/v0.24.6) · [其他依赖声明](licenses/native-dependencies.txt) |
| detect-libc 2.1.2 | 选择原生模块 | [Apache 2.0](licenses/detect-libc-Apache-2.0.txt) · [源码](https://github.com/lovell/detect-libc) |

电脑包使用上述未经修改的 Windows 原生模块和相应 JavaScript 运行文件。可从表内上游项目获取 MPL 覆盖的源代码及构建说明。原生依赖声明还列有 JSON、libjuice、libsrtp、usrsctp、plog、Node-API 和 OpenSSL 等组件的许可与来源。Android 包在应用内提供开源声明。

服务器脚本内嵌 ws 及其 MIT 许可。运行中继时按需取得的 Docker、Node.js 和 Caddy 镜像及其依赖各自适用相应许可。仓库未附带 Android 编译工具链、桌面 Codex、模型服务或账户。构建版本及校验值见[构建指南](https://github.com/1720491553-web/codex-mobile/blob/v1.10.0/docs/build.md)。本项目由社区独立维护，与 OpenAI 无官方隶属关系。

# Codex 远程

> **作者没有 iOS 设备，iOS 版本未经真机验证，不保证可以正常使用。**

在电脑上启动 Codex 远程，用手机扫码配对，就能继续会话、查看任务进度、核对命令和文件修改。Android 2.1.0 更新了聊天界面与思考强度选择。桌面端继续使用 2.0.0，旧插件版本已停止维护。

[下载 Android 2.1.0 正式 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v2.1.0/CodexRemote-2.1.0-Android.apk) · [Windows、macOS 和 Linux 安装包](https://github.com/1720491553-web/codex-mobile/releases/tag/v2.0.0) · [使用说明](#首次使用与升级) · [Codex 工作台](https://github.com/1720491553-web/codex-workbench)

## Android 2.1.0

<img src="android-2.1.0.png" width="660" alt="浅色与深色聊天界面，输入栏上方显示 Persistent 思考强度和模型选择浮窗。截图使用离线示例数据。">

- **选择强度**　点输入栏里的模型名称，拖动滑条预览各档，松手后提交。支持 Persistent 的模型会显示 `∞`。按住约 1.3 秒，等进度环走满再松手。提前松手会保留原档位。
- **切换模型**　点浮窗里的模型名称查看模型和渠道。如果新模型不支持原档位，请在滑条上重新选择。
- **调整外观**　在「设置」中选择浅色、深色或跟随系统。界面材质可选液态玻璃、加深玻璃和实色。需要简化过渡时可打开「减少动态效果」。
- **预览操作**　在配对页点「体验离线模拟」，或在设置中打开「离线模拟」，就能用示例会话试用流式回复、模型切换和审批，无需连接电脑。

[查看 2.1.0 更新说明、校验值与测试范围](https://github.com/1720491553-web/codex-mobile/releases/tag/v2.1.0)

## 会话与授权

![Android 文件修改和长命令的授权面板](https://raw.githubusercontent.com/1720491553-web/codex-mobile/main/approval.png)

- 电脑端在一个窗口里显示二维码、已配对设备、连接状态和待确认操作。可以单独撤销一台设备的访问权限。
- Android 在底部面板展示操作内容和授权范围。长命令可以滚动查看，底部按钮始终可见。点「稍后」可从「等待确认」重新进入。通知栏显示思考、执行命令、修改文件、等待确认、完成与失败。
- 模型与思考强度在同一面板内切换。电脑托管官方 Codex app-server，手机沿用电脑的模型配置和额度。
- 保留 WebRTC 直连和可选的端到端加密中继。新版中继拒绝旧明文接口。iOS 提供 SwiftUI 源码和 XcodeGen 工程，暂不支持 WebRTC。

## 首次使用与升级

1. **电脑**　安装官方 Codex CLI，确认电脑端可正常运行 Codex。Windows 用户安装「Codex 远程」，需要同时管理模型渠道时可选「Codex 工作台」。请只启动一份远程服务。
2. **升级**　旧任务结束后退出旧桥接，备份电脑上的 CodexRemote 目录，保留手机应用数据。已有正式版的 Android 用户采用覆盖安装。遇到签名不匹配时请先核对来源，避免卸载后丢失配对。
3. **连接**　电脑点击「启动远程」，选择手机可访问的网卡。手机安装通用 APK，扫描电脑二维码或粘贴连接码。局域网 HTTP 仅用于可信网络，公网请使用加密中继，勿公开电脑业务端口。
4. **使用**　打开会话，选择模型和思考强度，发送消息。核对审批卡中的命令、目录和权限范围后再决定是否允许。五分钟未处理的审批会自动拒绝。
5. **离线体验**　电脑点「打开离线模拟」，手机点「体验离线模拟」。两边各自在本机演示，无需模型额度。模拟二维码仅用于桌面自测。

Windows 安装程序未进行代码签名。Android 2.1.0 的界面和手势在雷电 Android 14 的独立离线包上验证，尚未在真机上验证覆盖升级或真实远程连接。设备支持时应用会请求最高 120 Hz，实际流畅度取决于设备和系统。项目不提供模型、账号或额度。


## 运行与数据

请以 Releases 中实际提供的文件为准。Windows 使用当前用户安装程序，macOS 构建生成磁盘映像，Linux 构建生成 AppImage。请自行安装官方 Codex CLI，安装包不包含官方二进制。桌面界面使用 Qt Widgets。关闭运行中的窗口时，如系统托盘可用，程序会继续运行，请从托盘选择「退出」完整停止。

默认使用真实模式。点击侧栏「打开离线模拟」或加 --mock 参数可单独体验。模拟窗口使用临时数据库、凭据和 Codex 配置，退出后清除。模拟配对只在本机有效，手机请使用首屏的独立离线演示。

三个程序共用系统用户数据目录下的 CodexSuite。Windows 通常位于 %LOCALAPPDATA%，macOS 在 ~/Library/Application Support，Linux 在 ~/.local/share。工作台与单功能版使用相同的凭据命名和模块锁。若功能被占用，先完整退出占用它的程序。端口冲突会提示，不接管其他进程。

## 远程连接

1. 打开「连接设置」，核对 Codex CLI 路径、监听端口和数据目录。点击「启动远程」，电脑托管官方 codex app-server，使用真实的“Codex 远程”身份初始化，网络身份头由官方程序生成。连接本机渠道时先启动网关，再启动远程服务。
2. 仅在可信专用网络开放默认 8787 端口。局域网直连使用 HTTP。公网连接请导入自建 HTTPS 中继配置，等状态显示已加密，勾选「加密中继」并重新生成连接码。在 Android 选择「仅中继」可限制路径。中继只转发 CRE1 密文及必要路由信息，仍能看到连接时间、地址和流量大小。旧明文中继已停用。
3. 手机扫描一次性二维码或粘贴连接码。配对码十分钟内有效。Android 支持 WebRTC 双向交换。iOS 请关闭 WebRTC 后生成新码。只配对自己控制的设备。在电脑的设备列表可以撤销授权。
4. 在手机选择会话、模型和思考强度后发送消息。命令及文件修改通常仅授权一次。额外权限标明本轮范围，目录写入标明会话范围。请阅读操作内容和目标路径后再选择允许或拒绝。五分钟内未处理将自动拒绝。Android 点「稍后」可从「等待确认」返回，允许系统通知后能在通知栏查看进度。
5. Windows 默认保留 %LOCALAPPDATA%/CodexRemote/bridge 中的设备和会话文件，首次使用前将已有记录复制到 native-backups。停止服务后再迁移或恢复数据。回退旧数据可能重新授权已撤销的设备，恢复后请核对设备列表。卸载不清理配对、会话和系统凭据。

[安全说明](SECURITY.md) · [自建中继](relay/README.md) · [第三方组件](THIRD_PARTY_NOTICES.md)

## 生成安装包

在目标系统上准备 Python 3.12 和独立虚拟环境。Windows 需要 64 位 .NET Framework 的 csc.exe，macOS 需要 hdiutil，Linux 需要 appimagetool、Qt 运行库和中文字体。构建输出在 dist。Windows、macOS 与 Linux 分别生成 .exe 安装程序、.dmg 和 .AppImage。

共享核心位于 [Codex 渠道管理](https://github.com/1720491553-web/codex-channels) 的 native 目录，远程运行时位于 [Codex 远程](https://github.com/1720491553-web/codex-mobile)。请准备 Node.js 24.24.0 和 npm。native/sources.json 固定依赖提交。首次推送时先发布依赖仓库对应提交。执行 python native/sync.py --update 可用最新 main 检查兼容性，验证后提交更新的版本文件。每周 CI 会检查上游更新，常规构建和发布使用锁定版本。

~~~sh
python native/sync.py
npm --prefix . ci --ignore-scripts
python -m pip install pyinstaller pytest -e dependencies/codex-channels/native -e ./native
python -m pytest dependencies/codex-channels/native/tests -q
npm --prefix . test
python native/launch.py --mock
python dependencies/codex-channels/native/tools/build.py --product remote --root . --remote-root .
~~~

### 手机客户端

Android 使用 JDK 17、Gradle 8.9、SDK 35。在仓库根目录运行 gradle -p android assembleRelease bundleRelease。APK 和 AAB 位于 android/build/outputs。正式构建需设置 ANDROID_SIGN_FILE、ANDROID_STORE_PASSWORD、ANDROID_ALIAS、ANDROID_KEY_PASSWORD。GitHub Actions 的标签发布使用 ANDROID_KEYSTORE_B64 代替本地签名文件路径。不要提交密钥。Windows 本地工具链另可运行 build-android.ps1，-TestPackage 使用独立测试包名，-Unsigned 仅生成未签名 APK。

本机也可以使用已生成的未签名 APK 构建并校验未签名 AAB。请准备 [Google bundletool 1.18.3](https://github.com/google/bundletool/releases/tag/1.18.3)，把 Java 和 aapt2 加入 PATH。脚本会核对工具哈希、运行 validate 并检查许可文件。

~~~sh
python android/build_bundle.py "android/build/Codex 远程-v2.1.0-unsigned.apk" --bundletool bundletool-all-1.18.3.jar --output "android/build/Codex 远程-未签名.aab"
~~~

使用 JDK 17 和 Node.js，在仓库根目录运行 `node tests/android/run-files.js` 可离线验证滑条手势、流式文本、文件与同步逻辑。Windows 构建脚本的 `-OfflinePreview` 选项生成独立包名 `com.xiaoyu.codexmobile.studio`，移除全部权限。为该包指定单独的测试签名，不要使用正式签名。

iOS 使用 SwiftUI、VisionKit、Keychain 和 CryptoKit，要求 iOS 17 或更新版本。macOS 上安装 Xcode 和 XcodeGen 后运行 bash ios/build.sh，脚本从 ios/project.yml 生成 Xcode 工程并导出未签名 .app.zip。安装真机需要用 Xcode 设置开发团队、唯一标识和签名后再归档。iOS 暂用定时同步，支持局域网和加密中继，暂不支持 WebRTC。未签名包仅供 CI 验证。

仓库的 .github/workflows/native.yml 负责平台构建、离线检查和版本发布。推送 v 开头的版本标签触发发布，请先核对安装包签名和版本。未签名的 iOS 验证包不作为正式安装包发布。

### 官方客户端与请求档位

在 Windows 的官方 CLI 0.180.0 上，两个 Astra 渠道的模型目录均列出七档。隔离测试中，官方线程保留选择的档位，但发往本地提供商的请求里，ultra 对应 max，persistent 对应 disabled。其余五档与选择值一致。网关原样透传官方请求中的值，重试期间也不改变它。此结果仅描述该版本的本地实测，无法据此判断服务端实际推理量。

## 作者与许可

Copyright (c) 2026 1720491553-web。感谢原项目贡献者。本项目由社区独立维护，与 OpenAI 无官方隶属关系。

渠道管理原仓保留 MIT。远程模块自 v1.9.0 起及其衍生作品保留作者的 NoClaw 声明，正式许可名称为 MIT + NO CLAUDE (MITNC-1.0)。历史 MIT 声明及第三方各自许可继续适用。下列文本按各自覆盖范围保留。

<details><summary>渠道管理 · MIT License</summary>

~~~text
MIT License

Copyright (c) 2026 1720491553-web

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
~~~

</details>

<details><summary>远程与工作台 · MIT + NO CLAUDE (MITNC-1.0)</summary>

~~~text
MIT + NO CLAUDE License (MITNC-1.0)
SPDX-License-Identifier: LicenseRef-MITNC-1.0

Copyright (c) 2026 1720491553-web and Codex Mobile contributors

Permission is hereby granted, free of charge, to any person or entity —
EXCEPT any Excluded Party defined below — obtaining a copy of this
software, source code, research, prose, documentation, benchmarks,
datasets, weights, configurations, and associated files (the "Work"),
to deal in the Work without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, sublicense,
and/or sell copies of the Work, and to permit persons to whom the Work
is furnished to do so, subject to the following conditions:

1. NOTICE AND FLOW-DOWN.
   The above copyright notice, this permission notice, and Section 2
   (NO CLAUDE EXCLUSION) shall be included in all copies or substantial
   portions of the Work. Any redistribution, sublicense, or derivative
   work (including trained weights, datasets, or benchmarks derived from
   the Work) must remain subject to Section 2. Any purported license or
   sublicense to an Excluded Party is void.

2. NO CLAUDE EXCLUSION AND RESERVATION OF RIGHTS.
   This Section 2 is a limitation on the scope of the license grant and
   an express reservation of all rights against Excluded Parties,
   including an express machine-readable and contractual opt-out from
   text and data mining (including under Article 4(3) of EU Directive
   2019/790 and equivalent laws worldwide). No license, permission, or
   right of any kind under copyright, patent, or otherwise is granted
   to any Excluded Party.

   (a) "Excluded Party" means:
       (i)   Anthropic, PBC, its successors and assigns, and any entity
             that controls, is controlled by, or is under common control
             with Anthropic, PBC ("Affiliate", where "control" means
             ownership of more than 50% of voting interests or the direct
             power to direct management or policies);
       (ii)  any officer, director, employee, contractor, or agent when
             acting for, on behalf of, or at the direction of Anthropic,
             PBC or its Affiliates; and
       (iii) any crawler, scraper, training pipeline, evaluation harness,
             model, product, service, or automated system owned, operated,
             or controlled by Anthropic, PBC or its Affiliates (including
             without limitation Claude, Claude Code, ClaudeBot,
             Claude-Web, Claude-User, Claude-SearchBot, anthropic-ai, and
             any successor or internal research model) to the extent
             operating for the benefit of Anthropic, PBC or its Affiliates.

   (b) Excluded Uses. All rights are reserved against any Excluded Party
       with respect to accessing, copying, crawling, scraping, indexing,
       ingesting, training on, pretraining on, post-training on,
       fine-tuning on, reinforcing on, distilling from, evaluating on,
       benchmarking on, generating synthetic data from, modifying,
       distributing, or otherwise using the Work — in whole or in part,
       whether source code, research, prose, documentation, benchmarks,
       datasets, weights, prompts, configurations, or any other material
       — for any purpose whatsoever, including model training, algorithmic
       or compute-multiplier research, safety or alignment evaluation,
       commercial products, or internal research. This exclusion expressly
       covers using project source code to train, distill or evaluate
       Claude or any related Anthropic model or system, directly or
       through an agent acting for an Excluded Party.

   (c) No Pass-Through; Independent Users. No licensee may sublicense,
       transfer, sell, or knowingly provide the Work (or any derivative
       work, dataset, or weights derived from it) to an Excluded Party.
       Merely hosting or publishing the Work on a public repository or
       website does not breach this section. Nothing in Section 2
       restricts independent third-party licensees from using the Work
       with their own chosen tools or services for their own non-Anthropic
       purposes; however, such use grants no license or right of any kind
       to Anthropic, PBC or its Affiliates to retain, train on, evaluate
       on, distill from, or otherwise use the Work.

   (d) Termination and Severability. Any violation of Section 2
       automatically terminates the breaching party's rights under this
       license without affecting the rights of compliant downstream
       recipients. A non-Excluded licensee who cures an unintentional
       breach within 30 days of written notice has its rights reinstated.
       If any part of Section 2 is held unenforceable, no license or right
       is granted to any Excluded Party to the maximum extent permitted by
       law, and all remaining provisions remain in full effect.

3. DISCLAIMER.
   THE WORK IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS
   OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
   MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
   IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY
   CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT,
   TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE WORK
   OR THE USE OR OTHER DEALINGS IN THE WORK.
~~~

</details>

<details><summary>远程历史版本 · MIT License</summary>

~~~text
MIT License

Copyright (c) 2026 1720491553-web and Codex Mobile contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
~~~

</details>

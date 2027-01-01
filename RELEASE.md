# Codex 远程 2.0.0 · 桌面与手机换代版

> **作者没有 iOS 设备，iOS 版本未经真机验证，不保证可以正常使用。**

在电脑上打开 Codex 远程，手机就能继续会话、看任务进度、核对命令和文件修改。2.0.0 将电脑端配对和设备管理迁入独立原生窗口。旧插件版本停止维护。

[下载与版本记录](https://github.com/1720491553-web/codex-mobile/releases) · [使用说明](https://github.com/1720491553-web/codex-mobile#远程连接) · [Codex 工作台](https://github.com/1720491553-web/codex-workbench)

![Android 文件修改和长命令的授权面板](https://raw.githubusercontent.com/1720491553-web/codex-mobile/main/approval.png)

## 这次更新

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

Windows 安装程序未进行代码签名。桌面使用回环模拟服务做了启动与流程测试，Android 在雷电 Android 14 的独立测试包上验证。macOS、Linux 和 iOS 构建仍需对应平台确认。项目不提供模型、账号或额度。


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

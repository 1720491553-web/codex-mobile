# Codex 远程 Android 2.1.0 · 液态玻璃与思考强度滑条

> **作者没有 iOS 设备，iOS 版本未经真机验证，不保证可以正常使用。**

本次只更新 Android 客户端。已有桌面端可以继续使用。首次安装请同时下载 [Codex 远程桌面版 2.0.0](https://github.com/1720491553-web/codex-mobile/releases/tag/v2.0.0)，也可以使用 [Codex 工作台](https://github.com/1720491553-web/codex-workbench) 的远程功能。

[下载 Android 正式 APK](https://github.com/1720491553-web/codex-mobile/releases/download/v2.1.0/CodexRemote-2.1.0-Android.apk) · [连接与审批指南](https://github.com/1720491553-web/codex-mobile#远程连接)

<img src="https://raw.githubusercontent.com/1720491553-web/codex-mobile/v2.1.0/android-2.1.0.png" width="660" alt="Codex 远程 Android 2.1.0 浅色与深色界面，使用离线示例数据">

## 这次更新

- 重新设计聊天首页、浮动输入栏和审批面板。宽屏可同时查看会话列表和对话。流式回复边生成边显示粗体、行内代码和代码块。
- 点输入栏中的模型名称，拖动滑条预览思考强度，松手后提交。点浮窗中的模型名称可切换模型和渠道。新模型不支持原档位时，手动选择后再同步。
- 在支持 Persistent 的模型上，按住右侧 `∞` 约 1.3 秒，进度环走满后松手启用。提前松手保留原档位。Ultra 和 Persistent 分别使用蓝紫色与紫色流光。
- 在「设置」中选择液态玻璃、加深玻璃或实色，可开启「减少动态效果」。支持的设备会显示玻璃折射、拖动放大和松手回弹。

## 安装与使用

1. 在 Android 8.0 或更新系统上安装附件 `CodexRemote-2.1.0-Android.apk`。已安装 2.0.0 正式版的用户请直接覆盖安装。若提示签名冲突，请先核对来源，避免卸载或清除数据导致配对丢失。
2. 首次连接时，在电脑上确认官方 Codex CLI 可用，点击「启动远程」，用手机扫码或粘贴连接码。局域网 HTTP 仅用于可信网络，公网连接请使用加密中继。
3. 打开会话，选择模型和思考强度，发送消息。遇到审批时，先核对命令、目录和权限范围，再选择允许或拒绝。选择「稍后」后可从「等待确认」返回。
4. 无需连接电脑也能体验界面。在配对页点「体验离线模拟」，或在设置中打开「离线模拟」。示例会话、回复与审批都在本地运行，不消耗模型额度。

## 安装包与验证

- 包名 `com.xiaoyu.codexmobile`，版本 `2.1.0`，版本代码 `21`。通用包包含 ARM64、ARMv7、x86 和 x86_64。
- APK SHA-256 `5a71230d22b6d2d824f1e0d876213e9f4395c471ce67705ea29127a31f25ad1d`
- Android v2/v3 签名与对齐校验通过，证书与 2.0.0 正式版一致。独立离线包在雷电 Android 14 上验证了界面与手势，尚未在真机上验证覆盖升级或真实远程连接。
- 应用在支持的设备上请求最高 120 Hz。模拟器滑条测试共 618 帧，19 帧超时，帧耗时中位数 9 毫秒，P95 为 15 毫秒。实际帧率因设备而异，本次测试未达到稳定 120 FPS。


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

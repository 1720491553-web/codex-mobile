# 用安卓手机继续电脑上的 Codex 会话

[返回项目首页](../README.md) · [下载手机端](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk) · [下载含桥接的 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip) · [查看发布说明](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.8.0)

第一次用，先在电脑上启动桥接，再让手机配对。已经连接的用户可以直接看[会话和模型](#会话和模型)、[附件和产物](#附件和产物)或[插件、技能和 MCP](#插件技能和-mcp)。

![首次配对三步示意图，电脑启动桥接、打开配对页、手机扫码或粘贴](images/connect.png)

## 连接电脑

### 第一步　在 Windows 电脑上启动

1. 确认 Windows 上的 Codex 已登录并支持 `app-server`。下载[电脑端 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip)，将压缩包内的 `codex-mobile` 文件夹完整解压到 `%USERPROFILE%\.codex\skills\`。别把它嵌套两层。已有同名目录时先保留原文件和自定义配置。
2. 打开 `codex-mobile` 文件夹，确认同级有 `SKILL.md`、`start.cmd`、`start.cjs` 和 `bridge` 文件夹。双击 **start.cmd**。脚本会检查本机 Node.js、SQLite 和已有桥接，默认不开公网隧道。
3. 保持窗口打开。若缺少可用的运行环境，安装 [Node.js](https://nodejs.org/zh-cn/download) 24.x 后重试。无需安装 npm 依赖。仅检查文件与 Node.js 时，可在该文件夹的 PowerShell 中运行 `.\start.cmd -Check`，不会启动服务。

系统询问防火墙权限时，仅在信任的专用网络允许访问。确认没有任务运行后，可在自己启动的服务窗口按 Ctrl+C 停止。若已检测到现有服务，请继续使用，避免启动第二个实例。

**已有部署的用户**也可选择[独立桥接包](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-Bridge-v1.8.0.zip)，进入包含 `server.js` 的文件夹运行 `node server.js`。两种电脑端不需要同时下载。Skill 默认将配对状态保存在 `%LOCALAPPDATA%\CodexRemote\bridge`，独立桥接默认保存在程序目录。已有配对请保留原数据目录和启动方式，切勿用新包覆盖 `state.json`。

### 第二步　在电脑浏览器里选择网卡

打开 [http://127.0.0.1:8788/pair](http://127.0.0.1:8788/pair)，等到下方显示「桥接服务运行中」。同一 Wi-Fi 优先选无线网卡，有线电脑选与手机在同一局域网的以太网卡。电脑可以用网线连接同一路由器。

**这个地址只在电脑上打开。** 手机里的 `127.0.0.1` 指向手机自身。给手机用的完整链接由配对页的「复制链接」按钮生成。

### 第三步　在安卓手机上配对

安装 [CodexRemote-v1.8.0.apk](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk)，要求 Android 8.0 或以上。系统询问安装来源时先核对文件和来源，只给本次使用的安装应用所需权限。更新同签名旧版请选择「更新」，请保留应用数据。

| 使用场景 | 操作 |
| --- | --- |
| 手机可以拍照 | 欢迎页点「扫码连接电脑」，授权相机，对准电脑配对页的二维码。 |
| 手机或雷电能安全共享剪贴板 | 电脑点「复制链接」，客户端点「粘贴配对链接」，核对电脑地址后点「连接电脑」。 |
| 模拟器没有相机 | 在电脑本地保存带完整白边的二维码图片，导入模拟器。在「粘贴配对链接」页点「从图片识别二维码」。 |

已经配过对，可在「设置」的连接区域重新扫码或粘贴。新链接通过连接验证后才会保存。配对完成后清理含二维码的截图和剪贴板内容。遇到复制问题可看[免扫码配对](pairing.md)。

## 首页和设置

<table>
<tr><td width="33%"><a href="images/dark.png"><img src="images/dark.png" alt="底栏点「更多」找工具" width="100%"></a></td><td width="33%"><a href="images/light.png"><img src="images/light.png" alt="右上角头像打开设置" width="100%"></a></td><td width="33%"><a href="images/settings.png"><img src="images/settings.png" alt="外观、工作区和连接" width="100%"></a></td></tr>
<tr><td align="center">底栏点「更多」找工具</td><td align="center">右上角头像打开设置</td><td align="center">外观、工作区和连接</td></tr>
</table>

- 在「更多」里长按资料库、项目或其他常用入口可固定到底栏。最多固定两项，再长按即可移除。
- 点右上角头像，在「设置」里选择跟随系统、浅色或深色。默认称呼是「我」，应用名是「Codex 远程」。
- 从「项目」查看最近会话使用的文件夹。「更改工作区」用于设置新对话的工作目录，已有对话保留原项目。请选一个允许手机访问和修改的专用目录。

## 会话和模型

<table>
<tr><td width="33%"><a href="images/chat.png"><img src="images/chat.png" alt="回复下方可复制、朗读或引用" width="100%"></a></td><td width="33%"><a href="images/quote.png"><img src="images/quote.png" alt="引用后在输入框继续写" width="100%"></a></td><td width="33%"><a href="images/readonly.png"><img src="images/readonly.png" alt="归档后底部显示只读提示" width="100%"></a></td></tr>
<tr><td align="center">回复下方可复制、朗读或引用</td><td align="center">引用后在输入框继续写</td><td align="center">归档后底部显示只读提示</td></tr>
</table>

1. 点左上角菜单，或从屏幕左边缘向右滑。输入会话标题或项目名搜索，点对应条目继续。长按条目可重命名、归档或取消归档。
2. 点屏幕顶部的应用名，选择模型并拖动思考强度滑条。核对弹层里显示「当前对话」还是「新对话的默认设置」，再点「同步并完成」。设置从下一条消息生效，可用档位由电脑提供。
3. 回答会逐段显示。点回复下的喇叭可朗读，点弯箭头引用，更多操作里可以分享。点输入框右下角的展开按钮可编辑长文本。
4. 归档会同步到电脑。要继续已归档对话，请先取消归档。电脑正在占用或处理任务时，手机可能暂时只读。等待任务完成再操作。

新建对话使用默认模型和强度，草稿与附件按会话区分。调整空白新对话的默认模型和强度也会更新电脑端的默认配置。

## 附件和产物

例如，要把两份材料整理成一份进度表，可以先检查工作区，再点输入框左边的「＋」，选择「拍照」「照片」或「文件」，等附件卡片出现。输入「请把这两份材料里的待办整理成进度表，保存为进度.md」。确认后自行发送，实际请求会使用电脑端账号额度。

**选中文件后就会上传到电脑。** 安卓端每个文件上限 11 MiB，空文件无法上传。点卡片上的 × 只移除草稿引用，已上传的副本仍在电脑工作区的 `chat-uploads` 文件夹。系统语音输入则先转成可编辑文字，需自行确认发送。

<table>
<tr><td width="25%"><a href="images/draft.png"><img src="images/draft.png" alt="发送前核对附件卡片" width="100%"></a></td><td width="25%"><a href="images/library.png"><img src="images/library.png" alt="按文件名、路径或类型筛选" width="100%"></a></td><td width="25%"><a href="images/text.png"><img src="images/text.png" alt="预览文本或下载完整文件" width="100%"></a></td><td width="25%"><a href="images/image.png"><img src="images/image.png" alt="点图片查看大图" width="100%"></a></td></tr>
<tr><td align="center">发送前核对附件卡片</td><td align="center">按文件名、路径或类型筛选</td><td align="center">预览文本或下载完整文件</td><td align="center">点图片查看大图</td></tr>
</table>

- 本轮新增或修改的文件会出现在会话的「最终产物」中。点文件名预览，点右侧箭头下载到手机的「下载」目录。
- 「资料库」汇总历史产物和工作区近期文件，所以这里能看到其他对话的文件。新对话的「最终产物」只显示它自己的回合文件。
- 文本最多预览前 65,536 个字符。图片可放大查看。暂不支持预览的格式请先下载，再用本机应用打开。文件移动或删除后需要刷新列表。

## 插件、技能和 MCP

从「更多」选择分类，或点「＋」里的「插件、技能和 MCP」。可以按名称或描述搜索，再点开条目查看详情。

<table>
<tr><td width="25%"><a href="images/tools.png"><img src="images/tools.png" alt="查看电脑提供的工具" width="100%"></a></td><td width="25%"><a href="images/plugin.png"><img src="images/plugin.png" alt="阅读插件说明和启用状态" width="100%"></a></td><td width="25%"><a href="images/mcp.png"><img src="images/mcp.png" alt="查看 MCP 工具和用途" width="100%"></a></td><td width="25%"><a href="images/added.png"><img src="images/added.png" alt="请求已写入输入框，尚未发送" width="100%"></a></td></tr>
<tr><td align="center">查看电脑提供的工具</td><td align="center">阅读插件说明和启用状态</td><td align="center">查看 MCP 工具和用途</td><td align="center">请求已写入输入框，尚未发送</td></tr>
</table>

| 类别 | 手机上可以做什么 |
| --- | --- |
| 插件 | 查看名称、说明与启用状态。例如电脑启用了文档插件，可请求它整理文档。 |
| 技能 | 查看电脑已有的技能说明，选择合适的工作流程。 |
| MCP | 查看电脑连接的外部服务及其工具描述。服务就绪且有可用工具时可以加入草稿。 |
| 联网搜索 | 在「＋」里选择「联网搜索」，为本条请求加上查找和引用资料的要求。 |

点「加入草稿」只会把请求写进输入框。补充要做的事，核对后再发送。电脑端是否安装、已登录、有权限及网络是否可用，都会影响实际结果。手机端没有自动安装插件或批准额外权限的功能。

### 电脑端 Skill 还能做什么

[技能说明](../skills/codex-mobile/SKILL.md)指导电脑端 Codex 检查桥接是否在线、排查配对、区分会话和产物、运行隔离测试。可以请它「检查 Codex 远程是否就绪，只看健康状态」。启动器和桥接都在技能包内，直接双击即可使用。

## 跨网络连接

手机使用 4G、5G 或其他 Wi-Fi 时，优先使用自己信任的专用网络。也可以通过**可信的 HTTPS 反向隧道**连接，无需自备公网 IP 或租服务器。电脑主动连接隧道服务，手机再访问这个服务提供的地址。公开版平时只启动桥接，开启隧道会扩大电脑可被访问的范围。第三方若负责终止 HTTPS，可能接触配对凭证及传输内容。

1. 先确认局域网配对可用。让可信隧道只转发到电脑的 `127.0.0.1:8787`，保留查询参数，允许流式输出，关闭代理响应缓冲。不要转发配对管理端口 8788。
2. 使用自己的 HTTPS 入口时，在启动桥接的同一 PowerShell 窗口先设置下方环境变量，再启动桥接。把示例域名换成实际根地址，不加路径、参数或凭证。变量只告诉配对页使用哪个地址，隧道需另行建立。

```powershell
$env:CODEX_MOBILE_REMOTE_URL = 'https://your-bridge.example'
# 在 Skill 目录运行，使用独立桥接包时改为 node server.js
.\start.cmd
```

3. 电脑配对页出现「远程隧道」后选中它，手机重新扫码或粘贴。临时域名变化后，要核对新地址并重新配对。不要继续向失去控制的旧域名发送信息。

独立桥接包和源码还附有可选的 `remote-tunnel.ps1` 和 `start-remote.vbs`，使用 OpenSSH 和第三方 Serveo，转发默认的 8787 端口。仅在确认信任服务并已通过独立可信渠道核验 SSH 主机密钥后使用。脚本会自动重连，首次使用建议前台运行并保留窗口。关闭时同时确认该隧道的 SSH 连接已经结束。第三方服务的可用性和地址可能变化。

## 常见问题

| 遇到的情况 | 先检查这些地方 |
| --- | --- |
| 找不到 `node` 或 `node:sqlite` | 安装 Node.js 24.x，重新打开 PowerShell，重新执行 `.\start.cmd -Check`。 |
| 配对页一直显示「启动中」 | 确认电脑端 Codex 已登录。若未自动找到可执行文件，启动前在同一窗口将 `$env:CODEX_MOBILE_BIN` 设为本机实际的 `codex.exe` 完整路径。 |
| 提示端口已占用 | 先打开[健康检查页](http://127.0.0.1:8787/health)。看到 `ready` 为 `true` 时，使用已经运行的服务。 |
| 电脑正常，手机连接超时 | 检查网卡、访客 Wi-Fi 隔离、VPN 路由及专用网络防火墙规则。手机浏览器可以用电脑的局域网地址和 8787 端口打开 `/health` 检查连通性。 |
| 连接失效或流式输出停住 | 点「对话选项」中的「刷新连接」。重新确认远程域名和代理是否支持实时推送，必要时重新配对。 |
| 没有语音输入或朗读 | 检查手机是否有可用的系统语音识别服务和中文语音包。可以改用输入法的语音键。 |
| 工具为空或没有加入草稿按钮 | 先检查电脑端是否启用并完成授权，再刷新工具列表。已归档或只读状态无法编辑。 |

请妥善保管电脑端的 `state.json`、日志、项目目录和配对信息。不要把运行目录整包分享。使用前建议备份重要工作与 Codex 本地数据。反馈问题时只提供版本、复现步骤和已遮挡私密内容的截图。

---

图中界面来自雷电 Android 14 独立离线测试包，模型、服务、对话及文件均为虚构示例。首图为操作示意图。真实跨网连接、工具执行、相机及语音能力需要在自己的环境中确认。

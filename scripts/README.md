# 发布脚本

普通安装请先看[电脑端图解](../docs/desktop.md)。这里介绍怎样从[干净源码](../docs/build.md)生成 Windows x64 分发包和中继工具。运行前请准备 Node.js 24.x、npm 和 Python 3.9 以上版本。

```powershell
npm ci --ignore-scripts --no-audit --no-fund
node scripts/check-license.cjs
node scripts/bundle-relay.js
.\scripts\relay-setup.cmd -Check
python scripts/package-release.py ..\release-1.10.0
```

输出路径必须是空目录或尚未创建的目录。不要将工作目录压缩分发。打包器根据明确的文件列表读取内容，校验锁文件版本、原生模块、图片识码依赖和许可，写入固定的归档时间并逐项回读。保留平台可选依赖，不能跳过 Windows x64 模块。只在 `dist` 目录内生成用于打包的中继脚本和离线图文教程。

| 脚本 | 职责 |
| --- | --- |
| `check-license.cjs` | 核对当前 MITNC-1.0、历史 MIT 和各包元数据 |
| `bundle-relay.js` 和 `deploy-relay.sh` | 内嵌经检查的中继源码、ws 运行文件和许可，生成 Linux 单文件安装器 |
| `relay-setup.cmd` 和 `relay-setup.cjs` | Windows 上的 SSH 安装与管理助手。传入 `-Check` 只做环境检查 |
| `package-release.py` | 输出完整 Skill、本地插件、独立桥接、中继助手四个 ZIP，以及 Linux 脚本和离线 HTML |
| `install-desktop.cmd` 与 `install-desktop.cjs` | 分发包中的 `install.cmd` 及其校验和安装逻辑。依赖打包阶段生成的 `setup-files.json` |
| `marketplace.json`、`plugin.json` | 放入插件包的本地源与插件描述。源码根目录不直接作为插件源注册 |

先比对独立生成的包，再在隔离的 Windows 账户中将两种安装包分别解压到不同的空目录。在每个解压目录运行 `.\install.cmd -Check`、`.\start.cmd -Check`、`.\start-parallel.cmd -Check`。使用独立的用户目录和 `CODEX_HOME` 测试注册、再次安装、旧目录保护、卸载和损坏文件提示。不要在生产桥接目录里运行升级测试。

APK 使用[Android 构建脚本](../build-android.ps1)单独编译和签名。发布时将两个签名 APK 与上述六个文件放在同一目录。离线教程在 ZIP 内叫「中继部署教程.html」，作为单独附件使用 `CodexRemote-Relay-Guide-v1.10.0.html`。对这八个文件生成 `SHA256SUMS.txt`。不要把测试包、设备截图原图、签名材料、会话或配对数据库加入附件。

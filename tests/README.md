# 如何隔离验证 v1.10.0

[构建环境](../docs/build.md) · [测试结果](../docs/release-1.10.0.md) · [打包说明](../scripts/README.md)

测试使用临时目录、虚构会话和独立端口。不要连接已配对的生产客户端、真实工作区或生产桥接。请先在干净的检出目录安装依赖，并按构建指南设置 JDK、Android SDK、ZXing 和 WebRTC 环境变量。

## 无设备回归

```powershell
$env:CODEX_BASH = Join-Path (Split-Path (Split-Path (Get-Command git).Source)) 'usr\bin\sh.exe'
node --test tests/*.test.js
node tests/android/run-pairing.js
node tests/android/run-files.js
node tests/android/run-relay.js
node scripts/check-license.cjs
```

Node 测试覆盖安装器、配对页面、局域网、WebRTC、中继、事件补收、电脑只读跟踪、归档、模型、文件与启动器。缺少 Bash 会跳过一项安装器测试，请核对汇总。Java 断言覆盖配对与二维码、游标去重、待确认任务、文件内容和卡片位置。run-relay.js 直接运行 Android 端 JCA 代码，与电脑验证多帧互通、乱序、重放、截断、混入别的请求和伪造标签。Node 集成测试只使用隔离端口，覆盖领取、加密上传下载、撤销、重连和显式兼容。

## 离线预览

```powershell
python tests/android/build-preview.py
adb devices
adb -s emulator-5554 install -r android/build/offline/preview.apk
adb -s emulator-5554 shell am start -n com.xiaoyu.codexmobile.qa/com.xiaoyu.codexmobile.MainActivity
```

示例设备号请换成自己的专用模拟器。先核对包名为 `com.xiaoyu.codexmobile.qa`、无网络权限、使用单独的离线测试密钥。预览包用虚构内容检查深浅色、侧栏、模型选择、文件卡片、断线提示及连接状态。不要把演示界面里的延迟数值当成网络测试结果。

## Android 传输与绘制测试

仅使用专用的 x86_64 Android 模拟器。先构建离线预览以生成独立的测试密钥。将 adb 加入 PATH。该脚本会安装或更新 `com.xiaoyu.codexmobile.lab`，启动这个隔离应用，并在结束时移除它创建的 adb reverse 映射。实验使用本机临时端口，禁止向真实服务提交任务。HTTPS 场景还需本机 Caddy、Python 的 cryptography 包，以及下方指向实际可执行文件的变量。临时 CA 只供本次实验使用，不更改系统信任库。

```powershell
$env:PYTHON = (Get-Command python).Source
$env:CADDY_BIN = (Get-Command caddy).Source
node tests/android/run-transport.js emulator-5554
python tests/android/run-https.py emulator-5554
```

这两条命令测试配对、流式事件、二进制文件、重连和回退。接着用下方命令分别测量 LAN、WebRTC 和本机 HTTPS 中继。各次操作串行执行，使用同一模拟器时不要并发运行。

```powershell
$env:CODEX_LAB_LIVE = 'lan'
node tests/android/run-transport.js emulator-5554
$env:CODEX_LAB_LIVE = 'p2p'
node tests/android/run-transport.js emulator-5554
$env:CODEX_LAB_LIVE = 'relay'
python tests/android/run-https.py emulator-5554
```

每条路径在长对话中检验 19 次可见更新。包括桌面任务开始与结束、手机端文字增量、主消息流暂停 1.45 秒、迟到事件重叠和任务结束。每次回执都检查实际路径、顺序、前台可见文字、只读状态或生成状态。电脑使用单调时钟记录从新事件到手机绘制回执的耗时。任一项达到 1000 毫秒即判失败。

**可选的只读历史测试**　将支持相应只读接口的 Codex 可执行文件放入 PATH，设置 `$env:CODEX_LAB_PERSISTED = '1'`，重复三条路径。[隔离读取器](android/isolated-history.js)使用独立的进程、临时主目录和 500 轮生成记录，只初始化并读取历史。手机侧仍接收本机模拟事件。不会使用现有账户、真实会话或模型服务。

测试后清除当前 PowerShell 会话里的 `CODEX_LAB_LIVE` 和 `CODEX_LAB_PERSISTED` 环境变量。传输测试不能代替真机相机、语音服务、真实模型、移动运营商或远程 VPS 验证。

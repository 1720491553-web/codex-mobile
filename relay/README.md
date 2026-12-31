# 自建中继管理员手册

普通用户请从[中文部署教程](../docs/relay.md)开始。这里说明服务边界、备份与意外中断后的恢复。脚本面向一台专用 Linux 服务器、一台 Windows 电脑和至多 32 台配对手机。请勿将它当作公共多人中继运行。

## 服务与数据流

1. Caddy 对外监听 TCP 80 和 443，自动申请证书。HTTPS 入口转发健康检查、加密信封、会话参数和 WSS 连接，旧 API 仅供明确选择的旧协议使用。它不开放电脑配对管理页。
2. Windows 导入配置后主动连接 `/relay/host/e2e/v1`，每次重连更换随机会话参数。手机先向服务器发起 HTTPS 请求，服务器通知在线电脑，再由电脑为每个请求建立独立的 `/relay/stream/…` 连接。家庭网络不用开放入站端口。机器人和模型请求仍由电脑端处理。
3. 中继只接受一条电脑控制连接，同时最多 16 个请求流。电脑配对记录和任务内容不会作为中继配置同步。设备验证在电脑完成。中继中的手机入口凭证不具有电脑端设备授权。
4. 手机在 `/relay/e2e/v1/session` 取得会话参数，通过 `/relay/e2e/v1` 发送 AES-256-GCM 信封。电脑在本地验证整个请求后再执行，按序加密流式响应和结束记录。手机逐帧验证认证标签，断线后重新协商。服务器不接收设备密钥，无法解密请求、结果或文件。地址、长度、时间、路由与入口认证仍对中继可见。
5. 旧模式由电脑在 `/relay/host` 显式选择，仅限临时兼容。此模式未端到端加密，服务器可以读取转发的内容。健康页的能力标记不等于某一条连接已经加密，请同时核对手机状态。
6. 默认不写访问日志、请求正文或文件内容，容器使用 `--log-driver none`，Caddy 丢弃运行日志。主机、云厂商或额外代理的记录策略需要另行检查。更换两端设备时请重新核对授权。

## 部署目录与权限

- 容器 `codex-remote-relay` 使用非特权用户运行。内部端口 8080 不发布到宿主机。`codex-remote-https` 只对外发布 80 和 443，容器间通过 `codex-remote-private` 网络通信。
- `/opt/codex-remote-relay/` 为 root 专用目录。`domain` 保存域名，`relay-config.json` 为 0600 的主配置，`private/worker.json` 为容器只读副本。脚本要求默认本机 Docker Engine 和兼容的 UID 映射。不要使用共享容器主机上的不可信管理员账户。
- `codex-remote-https-data` 卷保存证书和私钥。请使用服务器厂商提供的加密备份或快照，保护主目录及证书卷。备份与登录权限分开保管。不要展示完整的 `docker inspect` 输出、配置正文、二维码和日志。
- 重新安装会沿用原配置。若主配置丢失或与运行副本不一致，请先停止中继并从同一实例的可信备份恢复原文件、权限和域名。不要通过删除目录、重新生成密钥或放宽文件权限来绕过检查。

## 服务器无法从镜像仓库下载时

在能访问 Docker 官方仓库、与目标服务器 CPU 架构相同的可信 Linux 主机准备镜像。下方命令适用于当前版本，升级时以新版脚本为准。请通过受信任的 SSH 或 SFTP 传输文件，并在两台主机核对 SHA256 一致。传输的是公开基础镜像，切勿附带运行配置、证书或私钥。

```bash
docker pull node:24-alpine
docker pull caddy:2.11.9-alpine
docker save -o relay-images.tar node:24-alpine caddy:2.11.9-alpine
sha256sum relay-images.tar
```

在目标服务器上安装并启动 Docker Engine。确认文件校验值再执行下面的命令，将域名换成自己的。只有发布版的单文件安装脚本包含已核验的 ws 运行文件。预加载模式跳过镜像更新，需要管理员自行保持镜像受信任且及时更新。服务器仍需要公网 DNS 和 HTTPS 证书签发服务。

```bash
sha256sum relay-images.tar
sudo docker load -i relay-images.tar
sudo env CODEX_RELAY_IMAGES=local bash CodexRemote-Relay-v1.10.0.sh install relay.example.org
```

## 意外中断后如何恢复

初次申请证书超时，先修复 DNS、端口或服务器时间，再选「2 检查状态」。只有在更新意外中断，且脚本明确提示恢复时才需要下面的操作。暂停、恢复和更新都会影响在线连接。

1. 保留容器、证书卷、安装目录及其中的隐藏文件。先做加密快照。不要运行容器清理、卷清理或重装系统。
2. 用同一份部署助手选「8 恢复意外中断的更新」。在 Linux 上也可以运行下面的命令。

```bash
sudo bash CodexRemote-Relay-v1.10.0.sh recover
```

3. 如果新版本尚未通过 HTTPS 检查，脚本会优先恢复上次的容器及 Caddy 配置。若已经通过检查但清理中断，会再次验证新容器，再完成清理。没有待恢复的更新时不会修改服务。
4. 再次检查本机状态，并在外网手机上访问 `https://你的域名/healthz`。确认电脑配对页显示「中继已连接 · 端到端加密 v1」，手机使用「仅中继」能收到心跳后，再切回「自动」。

```bash
sudo bash CodexRemote-Relay-v1.10.0.sh status
```

## 脚本无法判断更新进度

如果发现 `-previous` 容器却缺少更新标记，或同名资源的归属不一致，脚本会退出。管理员可以用下列只读命令核对名称、镜像、状态、部署标记和时间。输出无需发送给任何人。

```bash
sudo docker ps -a --filter label=org.codex-remote.managed=1 --format '{{.Names}}  {{.Image}}  {{.Status}}  {{.CreatedAt}}'
sudo docker volume ls --filter label=org.codex-remote.managed=1
sudo docker network ls --filter label=org.codex-remote.managed=1
```

不要猜测哪个容器可以删除。无法确认上一次有效版本时，请恢复已验证的完整服务器快照，或在另一台可信主机重新部署并重新配对。恢复前确保旧实例已经停用，避免两台电脑连接到相同的服务器配置。

## 发生泄露或设备遗失

如果丢失手机，从电脑本机配对页撤销对应设备。若泄露服务器主配置，电脑端先点「断开并忘记」，暂停中继，撤销不认识的设备并停用旧服务器。使用新的可信实例和配置重新部署、配对。卸载时保留的旧配置不能用于轮换密钥。

## 维护源码

`relay/server.js` 实现服务，`shared/relay-protocol.js` 定义路径、正文上限和分块规则，`desktop/connection/relay-client.js` 实现主动出站的电脑端。加解密仅在电脑的 `desktop/connection/relay-e2e.js` 和手机的 `RelayEnvelope.java` 内进行。安装器使用项目根目录作为构建上下文的结构模板，实际只把明确列出的文件复制到临时构建目录。请用 `node scripts/bundle-relay.js` 重新生成单文件部署包，勿提交真实配置或证书。

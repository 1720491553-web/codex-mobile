#!/usr/bin/env bash
# Codex Remote · one optional private relay per desktop. Run on a dedicated Linux server.
set +x
set -euo pipefail
umask 077
export LC_ALL=C
area=/opt/codex-remote-relay
app=codex-remote-relay
edge=codex-remote-https
network=codex-remote-private
volume=codex-remote-https-data
owner=org.codex-remote.managed
config="$area/relay-config.json"
image=codex-remote-local:1.10.0
edge_image=caddy:2.11.9-alpine
node_image=node:24-alpine
fail(){ printf '%s\n' "$*" >&2; exit 1; }
usage(){
  printf '%s\n' 'Codex 远程 · 自建中继（请将下面的文件名替换为下载的文件名）' \
    '  bash deploy-relay.sh check 你的域名              只检查参数和依赖' \
    '  sudo bash deploy-relay.sh install 你的域名       初次安装，已安装时保留原配置' \
    '  sudo bash deploy-relay.sh export                 导出当前登录用户可下载的私密副本' \
    '  sudo bash deploy-relay.sh status                 检查运行状态和 HTTPS' \
    '  sudo bash deploy-relay.sh stop                   暂停中继' \
    '  sudo bash deploy-relay.sh start                  恢复中继' \
    '  sudo bash deploy-relay.sh update                 用当前脚本更新，沿用配置' \
    '  sudo bash deploy-relay.sh recover                更新意外中断时恢复已验证的版本' \
    '  sudo bash deploy-relay.sh uninstall              移除专用容器和网络，保留配置与证书' \
    '仅为专用服务器设计。先把域名解析到服务器并放行 TCP 80、443。'
}
valid_domain(){
  local item
  [[ "$1" != .* && "$1" != *..* && "$1" =~ ^[a-z0-9.-]+\.([a-z]{2,63}|xn--[a-z0-9-]+)$ && ${#1} -le 253 ]] || return 1
  local IFS=.
  for item in $1;do [[ "$item" =~ ^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$ ]] || return 1;done
}
transfer_dir(){ [[ "$1" =~ ^[a-f0-9]{32}$ ]] || fail '临时导出编号无效。'; printf '/tmp/codex-remote-%s' "$1"; }
operation=${1:-install}
domain=${2:-}
if (( $# > 2 ));then usage;exit 2;fi
case "$operation" in
  -h|--help|help) usage;exit 0;;
  install|check)
    if [[ -z "$domain" ]];then read -r -p '请输入已解析到本服务器的域名（不要带 https://） ' domain;fi
    domain=${domain,,}
    valid_domain "$domain" || fail '域名格式无效。请用英文域名或 Punycode，不加端口、路径、空格和 https://。'
    if [[ "$operation" == check ]];then
      printf '域名格式正确 %s\n' "$domain"
      for bin in docker curl openssl flock;do if command -v "$bin" >/dev/null;then printf '%s 已找到\n' "$bin";else printf '缺少 %s\n' "$bin";fi;done
      printf '%s\n' '仅检查参数与工具，未更改系统。未验证 DNS、端口和证书。';exit 0
    fi;;
  finish)
    folder=$(transfer_dir "$domain")
    if [[ -d "$folder" && ! -L "$folder" && -O "$folder" ]];then
      rm -f -- "$folder/relay-config.json";rmdir -- "$folder"
    fi
    if [[ "$0" == ".codex-remote-$domain.sh" && -f "$0" && -O "$0" && ! -L "$0" ]];then rm -f -- "$0";fi
    exit 0;;
  export) transfer_id="$domain";domain='';;
  start|stop|status|update|recover|uninstall) [[ -z "$domain" ]] || fail '此命令无需域名。';;
  *) usage;exit 2;;
esac
[[ "$EUID" == 0 && "$(uname -s)" == Linux ]] || fail '请在自己的 Linux 服务器上用 sudo bash 运行。'
[[ -z "${DOCKER_HOST:-}" || "${DOCKER_HOST:-}" == unix:///var/run/docker.sock ]] || fail '需要本机 Docker Engine。'
[[ "${DOCKER_CONTEXT:-default}" == default ]] || fail '请先切回本机默认 Docker 上下文。'
command -v flock >/dev/null || fail '缺少 flock，请安装 util-linux。'
exec 9>/run/codex-remote-relay.lock
flock -n 9 || fail '另一个部署操作正在进行，请稍后重试。'
if [[ "$operation" == install ]];then
  missing=()
  if ! command -v docker >/dev/null;then
    missing+=(docker.io)
  elif ! command -v dockerd >/dev/null && ! docker info >/dev/null 2>&1;then
    fail '已安装 Docker 客户端，未找到本机引擎。请先启动或安装 Docker Engine。'
  fi
  command -v curl >/dev/null || missing+=(curl)
  command -v openssl >/dev/null || missing+=(openssl)
  if (( ${#missing[@]} ));then
    command -v apt-get >/dev/null || fail '请先安装 Docker Engine、curl、openssl，再重新运行。'
    printf '需通过系统软件源安装 %s，安装 Docker 会创建容器网络。\n' "${missing[*]}"
    read -r -p '同意安装？输入 yes 确认，其他输入将退出 ' agree
    [[ "$agree" == yes ]] || fail '未安装任何依赖。'
    apt-get update
    # Debian 13 splits the Docker CLI from the daemon. Ubuntu releases may bundle both.
    if ! command -v docker >/dev/null && apt-cache show docker-cli >/dev/null 2>&1;then missing+=(docker-cli);fi
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends "${missing[@]}" ca-certificates
    if ! docker info >/dev/null 2>&1 && command -v systemctl >/dev/null && command -v dockerd >/dev/null;then
      systemctl start docker
    fi
  fi
fi
[[ ! -L "$area" ]] || fail '安装目录不能为符号链接。'
if [[ -e "$area" ]];then
  [[ -d "$area" && -f "$area/.codex-remote" && -O "$area" && ! -L "$config" ]] || fail '目录已存在但不是本脚本创建的目录，未修改。'
  [[ ! -L "$area/domain" && ! -L "$area/private" && ! -L "$area/Caddyfile" && ! -L "$area/.codex-remote" ]] || fail '安装目录含意外链接，已退出。'
  for entry in .issued .updating .verified Caddyfile.previous Caddyfile.next relay-config.json.tmp private/worker.json private/worker.next;do
    [[ ! -L "$area/$entry" ]] || fail '安装目录内有意外的链接，未继续操作。'
  done
  if [[ -f "$area/domain" ]];then
    previous=$(<"$area/domain")
    [[ -z "$domain" || "$domain" == "$previous" ]] || fail '已有其他域名的配置，已保留原服务。'
    domain="$previous";valid_domain "$domain" || fail '已有域名配置损坏，请核对。'
  elif [[ -e "$config" || -e "$area/.issued" || -e "$area/private/worker.json" ]];then
    [[ "$operation" == stop ]] || fail '原域名记录缺失，已保护现有配置。请先从备份恢复 domain。'
  fi
  if [[ "$operation" != stop && "$operation" != uninstall ]];then
    if [[ -e "$area/.issued" || -e "$area/private/worker.json" || -e "$area/Caddyfile" ]];then
      [[ -f "$config" && -s "$config" && -O "$config" ]] || fail '主配置缺失，未生成新密钥。请先从备份恢复 relay-config.json。'
      if [[ -e "$area/private/worker.json" ]];then
        cmp -s -- "$config" "$area/private/worker.json" || fail '主配置与运行副本不一致，请核对备份后再操作。'
      fi
    fi
  fi
elif [[ "$operation" != install ]];then fail '尚未安装本中继。';fi
if [[ -z "$domain" && "$operation" != stop && "$operation" != uninstall ]];then fail '未找到服务器域名。';fi
if [[ "$operation" == export ]];then
  [[ -s "$config" && -f "$config" && -O "$config" && ! -L "$config" ]] || fail '未找到原配置。'
  if [[ -z "$transfer_id" ]];then transfer_id=$(openssl rand -hex 16);fi
  folder=$(transfer_dir "$transfer_id")
  uid=${SUDO_UID:-0};gid=${SUDO_GID:-0}
  [[ "$uid" =~ ^[0-9]+$ && "$gid" =~ ^[0-9]+$ ]] || fail '无法确认登录用户。'
  mkdir -m 700 -- "$folder" || fail '临时目录冲突，请重新运行。'
  install -m 0600 -o "$uid" -g "$gid" "$config" "$folder/relay-config.json"
  chown "$uid:$gid" "$folder"
  printf '请用当前 SSH 登录用户下载 %s/relay-config.json\n' "$folder"
  printf '导入后清理临时副本（不要加 sudo）  bash %s finish %s\n' "$0" "$transfer_id"
  exit 0
fi
command -v docker >/dev/null && docker info >/dev/null 2>&1 || fail 'Docker 服务不可用，请先启动 Docker Engine。'
[[ "$(docker context inspect --format '{{.Endpoints.docker.Host}}')" == unix:///var/run/docker.sock ]] || fail '仅支持本机默认 Docker Engine。'
exists(){ docker "$1" inspect "$2" >/dev/null 2>&1; }
managed(){
  local kind="$1" name="$2" format='{{index .Labels "org.codex-remote.managed"}}'
  if [[ "$kind" == container || "$kind" == image ]];then format='{{index .Config.Labels "org.codex-remote.managed"}}';fi
  if exists "$kind" "$name";then
    [[ "$(docker "$kind" inspect --format "$format" "$name")" == '1' ]] || fail "发现同名的非本项目资源 $name，已退出。"
  fi
}
managed container "$app";managed container "$edge";managed network "$network";managed volume "$volume"
interrupted=false
for old in "$app-previous" "$edge-previous";do
  managed container "$old"
  if exists container "$old";then interrupted=true;fi
done
if [[ -e "$area/.updating" || -e "$area/.verified" ]];then interrupted=true;fi
if [[ "$interrupted" == true && "$operation" != recover && "$operation" != stop ]];then
  fail '检测到中断的更新。请先选 8 或运行 recover。原配置和容器均已保留。'
fi
health(){
  local attempt result max=${1:-1}
  for ((attempt=1;attempt<=max;attempt++));do
    if result=$(curl --noproxy '*' --fail --silent --max-time 5 --resolve "$domain:443:127.0.0.1" "https://$domain/healthz") && [[ "$result" == *'"service":"codex-remote-relay"'* ]];then
      if [[ "$result" == *'"e2e":[1]'* ]];then
        printf '%s\n' '支持端到端加密 v1。请在手机「仅中继」验证实际连接。'
      elif [[ "${2:-}" == require-e2e ]];then
        printf '%s\n' '新版中继未报告端到端加密能力，请检查部署版本。' >&2;return 1
      else
        printf '%s\n' '旧中继未端到端加密。请使用新版脚本执行 update。' >&2
      fi
      printf 'HTTPS 已就绪 https://%s/healthz\n' "$domain";return 0
    fi
    if (( attempt < max ));then sleep 3;fi
  done
  printf '%s\n' 'HTTPS 尚未通过本机校验。请核对域名解析、80/443 端口、证书签发和服务器时间，再运行 status。' >&2;return 1
}
stop_managed(){ local item;for item in "$edge" "$app";do if exists container "$item";then docker stop "$item" >/dev/null;fi;done; }
remove_managed(){ local item;stop_managed;for item in "$edge" "$app";do if exists container "$item";then docker rm "$item" >/dev/null;fi;done; }
hint(){
  printf '%s\n' "配置保存在 $config。普通用户用 sudo bash $0 export 获取临时副本。不要分享配置。" \
    '电脑配对页展开「自建服务器中继」，导入文件并核对域名。手机端仍须单独开启。'
}
finish_update(){
  local item
  for item in "$edge-previous" "$app-previous";do
    if exists container "$item";then managed container "$item";docker rm "$item" >/dev/null;fi
  done
  rm -f -- "$area/Caddyfile.previous" "$area/.verified"
}
restore_update(){
  local item
  # A partial rename is possible. Check all old resources before touching replacements.
  for item in "$edge" "$app";do
    if ! exists container "$item-previous" && ! exists container "$item";then
      fail "缺少 $item 及其备份，未继续恢复。请联系服务器管理员。"
    fi
  done
  [[ -s "$area/Caddyfile.previous" ]] || fail '缺少上次的 HTTPS 配置，未继续恢复。'
  for item in "$edge" "$app";do
    if exists container "$item-previous";then
      managed container "$item-previous"
      if exists container "$item";then managed container "$item";docker rm -f "$item" >/dev/null || return 1;fi
      docker rename "$item-previous" "$item" || return 1
    fi
  done
  install -m 644 "$area/Caddyfile.previous" "$area/Caddyfile.next" || return 1
  mv -f -- "$area/Caddyfile.next" "$area/Caddyfile" || return 1
  docker start "$app" "$edge" >/dev/null || return 1
  health 10 || return 1
  rm -f -- "$area/.updating" "$area/Caddyfile.previous"
}
case "$operation" in
  recover)
    [[ "$interrupted" == true ]] || { printf '%s\n' '没有发现中断的更新，未更改服务。';exit 0; }
    if [[ -f "$area/.updating" && ! -e "$area/.verified" ]];then
      printf '%s\n' '正在恢复上次通过检查的旧容器。'
      restore_update
    elif [[ -f "$area/.verified" && ! -e "$area/.updating" ]];then
      docker start "$app" "$edge" >/dev/null
      health 10
      finish_update
    else fail '无法确定更新进度，保留所有容器和证书。请按管理员恢复说明处理。';fi
    printf '%s\n' '恢复完成，请再用手机检查外网访问。';exit 0;;
  status)
    docker ps -a --filter "label=$owner=1" --format '{{.Names}}  {{.Status}}'
    exists container "$app" && exists container "$edge" || fail '中继容器不完整，请重新执行 install。'
    health;exit;;
  stop)
    stop_managed
    for old in "$edge-previous" "$app-previous";do if exists container "$old";then docker stop "$old" >/dev/null;fi;done
    printf '%s\n' '中继已停止。';exit;;
  start) docker start "$app" "$edge" >/dev/null;health 10;hint;exit;;
  uninstall)
    remove_managed
    if exists network "$network";then docker network rm "$network" >/dev/null;fi
    printf '%s\n' "已移除本项目容器和网络。保留 $area、证书卷 $volume、镜像和系统软件。";exit;;
  update)
    exists container "$app" && exists container "$edge" || fail '没有完整的现有安装。请先用 install 安装。'
    [[ "$(docker container inspect --format '{{.State.Running}}' "$app")" == true && "$(docker container inspect --format '{{.State.Running}}' "$edge")" == true ]] || fail '中继已暂停，请先执行 start，再更新。';;
  install)
    if exists container "$app" && exists container "$edge";then
      [[ -s "$config" && -f "$config" && -O "$config" ]] || fail '现有配置缺失，已停止。'
      printf '%s\n' '已安装，保留原配置。需要更新时使用 update。';docker start "$app" "$edge" >/dev/null;health 10;hint;exit
    fi;;
esac
managed image "$image"
if [[ ! -d "$area" ]];then install -d -m 700 "$area";touch "$area/.codex-remote";fi
chmod 700 "$area"
[[ -f "$area/domain" ]] || printf '%s\n' "$domain" > "$area/domain"
if [[ ! -e "$config" ]];then
  [[ "$operation" == install ]] || fail '未找到原配置，更新已停止。'
  secret=$(openssl rand -hex 32);[[ "$secret" =~ ^[a-f0-9]{64}$ ]] || fail '无法生成服务器配置。'
  printf '{"version":1,"url":"https://%s","secret":"%s"}\n' "$domain" "$secret" > "$config.tmp"
  unset secret;chmod 600 "$config.tmp";mv "$config.tmp" "$config"
fi
[[ -s "$config" && -f "$config" && -O "$config" ]] || fail '中继配置无效，未覆盖原文件。'
chmod 600 "$config"
touch "$area/.issued"
install -d -m 700 "$area/private"
[[ ! -L "$area/private/worker.json" ]] || fail '请检查安装目录。'
install -m 0400 -o 1000 -g 1000 "$config" "$area/private/worker.next"
mv -f -- "$area/private/worker.next" "$area/private/worker.json"
stage=$(mktemp -d "$area/source.XXXXXXXX")
cleanup(){ if [[ "$stage" == "$area"/source.???????? && -d "$stage" && ! -L "$stage" ]];then rm -rf -- "$stage";fi; }
trap cleanup EXIT
mkdir -p "$stage/relay" "$stage/shared"
# BEGIN SOURCES
root=$(cd "$(dirname "$0")/.." && pwd)
cp "$root"/relay/{server.js,package.json,package-lock.json,Caddyfile,Dockerfile} "$stage/relay/"
cp "$root/shared/relay-protocol.js" "$stage/shared/"
cp "$root/LICENSE" "$stage/"
mkdir -p "$stage/licenses"
cp "$root/licenses/v1.8.0-MIT.txt" "$stage/licenses/"
# END SOURCES
# Build and validate before stopping the old installation. No credentials enter the build context.
# Default to the Docker Official Images. Only use a second registry with explicit consent.
case "${CODEX_RELAY_IMAGES:-docker}" in
  docker)
    if ! docker pull "$node_image" || ! docker pull "$edge_image";then
      printf '%s\n' 'Docker Hub 下载失败。也可从 Amazon ECR Public 的 Docker Official Images 镜像库获取同名版本。' >&2
      read -r -p '同意改用 Amazon ECR Public？输入 yes 才会继续 ' alt
      [[ "$alt" == yes ]] || fail '未继续下载，保留现有配置。'
      node_image="public.ecr.aws/docker/library/$node_image";edge_image="public.ecr.aws/docker/library/$edge_image"
      docker pull "$node_image" && docker pull "$edge_image" || fail '镜像下载未完成，请检查服务器网络。'
    fi;;
  local)
    [[ -s "$stage/relay/vendor/ws/index.js" ]] || fail '预加载模式请使用发布的单文件脚本。'
    docker image inspect "$node_image" >/dev/null && docker image inspect "$edge_image" >/dev/null || fail '本机缺少配套的 Node 或 Caddy 镜像。'
    printf '%s\n' '使用管理员预先导入的 Docker 镜像。';;
  *) fail '镜像来源无效。';;
esac
build_opts=()
if [[ -f "$stage/relay/vendor/ws/index.js" ]];then build_opts+=(--network none);fi
docker build "${build_opts[@]}" --build-arg "NODE_BASE=$node_image" --label "$owner=1" -f "$stage/relay/Dockerfile" -t "$image" "$stage"
docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
  -e "RELAY_DOMAIN=$domain" -v "$area/private/worker.json:/run/secrets/relay-config.json:ro" "$image" node -e '
    try {
      const cfg=JSON.parse(require("fs").readFileSync("/run/secrets/relay-config.json","utf8"));
      if(cfg.version!==1 || cfg.url!=="https://"+process.env.RELAY_DOMAIN || !/^[0-9a-f]{64}$/.test(cfg.secret))throw Error();
      require("./relay/server").createRelay(cfg.secret).close();
    } catch {process.exit(1)}' || fail '中继容器无法读取配置，请检查 Docker 用户映射和文件权限。'
docker run --rm --network none -e "RELAY_DOMAIN=$domain" -v "$stage/relay/Caddyfile:/etc/caddy/Caddyfile:ro" "$edge_image" caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
exists network "$network" || docker network create --label "$owner=1" "$network" >/dev/null
exists volume "$volume" || docker volume create --label "$owner=1" "$volume" >/dev/null
# Keep the previous containers and their bind-mount inodes until the new HTTPS check passes.
common=(--detach --network "$network" --label "$owner=1" --restart unless-stopped --security-opt no-new-privileges --log-driver none)
rollback(){
  local result=$? item
  trap - EXIT INT TERM HUP
  if [[ "$operation" == update ]];then
    printf '%s\n' '更新未通过，尝试恢复原容器。' >&2
    restore_update || printf '%s\n' '恢复未完成。请在检查服务器后运行 recover。' >&2
  fi
  cleanup
  exit "$result"
}
if [[ "$operation" == update ]];then
  [[ -f "$area/Caddyfile" ]] || fail '缺少原 HTTPS 配置，无法安全更新。'
  install -m 644 "$area/Caddyfile" "$area/Caddyfile.previous"
  touch "$area/.updating"
  trap rollback EXIT
  trap 'exit 130' INT TERM HUP
  stop_managed
  docker rename "$app" "$app-previous"
  docker rename "$edge" "$edge-previous"
else
  remove_managed
fi
install -m 644 "$stage/relay/Caddyfile" "$area/Caddyfile.next"
mv -f -- "$area/Caddyfile.next" "$area/Caddyfile"
docker run "${common[@]}" --name "$app" --read-only --cap-drop ALL --memory 256m --pids-limit 128 \
  -v "$area/private/worker.json:/run/secrets/relay-config.json:ro" "$image" >/dev/null
if ! docker run "${common[@]}" --name "$edge" -p 80:80 -p 443:443 -e "RELAY_DOMAIN=$domain" \
  -v "$area/Caddyfile:/etc/caddy/Caddyfile:ro" -v "$volume:/data" "$edge_image" >/dev/null;then
  stop_managed;fail '无法启动 HTTPS，请检查 80 和 443 是否被其他服务占用。脚本不会停止其他服务。'
fi
printf '%s\n' '正在等待 HTTPS 证书，请稍候。'
health 16 require-e2e
trap cleanup EXIT
trap - INT TERM HUP
if [[ "$operation" == update ]];then
  mv -- "$area/.updating" "$area/.verified"
  finish_update
fi
hint

# Sourced by the disposable installer test ONLY. All operations stay in its temporary directory.
set +o posix
export PATH="/usr/bin:$PATH"
trap 'printf "fixture error at line %s\n" "$LINENO" >&2' ERR
flock(){ return 0; }
openssl(){ printf 'f%.0s' {1..64}; }
chmod(){ :; }
chown(){ :; }
sleep(){ :; }
apt-get(){ return 1; }
install(){
  if [[ "$1" == -d ]];then mkdir -p -- "${!#}";else cp -- "${@: -2:1}" "${!#}";fi
}
curl(){
  [[ -f container-codex-remote-https && -f container-codex-remote-relay ]] || return 1
  [[ $(<container-codex-remote-https) == running && $(<container-codex-remote-relay) == running ]] || return 1
  if [[ -f old-protocol ]];then printf '{"ok":true,"service":"codex-remote-relay"}\n';return;fi
  printf '{"ok":true,"service":"codex-remote-relay","e2e":[1]}\n'
}
docker(){
  local cmd=$1 sub=${2:-} last=${!#} name arg
  case "$cmd" in
    context) printf 'unix:///var/run/docker.sock';;
    ps|info) return 0;;
    pull) if [[ -f no-download && "$2" != public.ecr.aws/* ]];then return 1;fi;return 0;;
    build) [[ "$*" == *"--network none"* && -f "$last/relay/vendor/ws/lib/websocket-server.js" && -s "$last/relay/server.js" && -s "$last/shared/relay-protocol.js" && ! -e "$last/relay-config.json" ]];;
    image) [[ "$last" == node:24-alpine || "$last" == caddy:2.11.9-alpine ]];;
    container|network|volume)
      name="$cmd-$last"
      case "$sub" in
        inspect)
          [[ -e "$name" ]] || return 1
          if [[ "$*" == *'State.Running'* ]];then if [[ $(<"$name") == running ]];then echo true;else echo false;fi
          elif [[ "$*" == *'--format'* ]];then if [[ -e unmanaged ]];then echo 0;else echo 1;fi;fi;;
        create) touch "$name";;
        rm) rm -- "$name";;
        *) return 2;;
      esac;;
    run)
      if [[ "$2" == --rm ]];then return 0;fi
      while [[ $# -gt 0 && "$1" != --name ]];do shift;done
      [[ $# -gt 1 ]] || return 2
      if [[ "$2" == codex-remote-https && -e fail-next-https ]];then rm -- fail-next-https;return 1;fi
      echo running > "container-$2";;
    stop) echo stopped > "container-$2";;
    start) shift;for arg in "$@";do [[ -f "container-$arg" ]] || return 1;echo running > "container-$arg";done;;
    rm) shift;for arg in "$@";do if [[ "$arg" != -f ]];then rm -- "container-$arg";fi;done;;
    rename) mv -- "container-$2" "container-$3";;
    *) return 2;;
  esac
}

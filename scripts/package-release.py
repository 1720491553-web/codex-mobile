"""Build deterministic, allow-listed Windows and relay archives. Python 3.9+."""
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED
import hashlib, json, re, subprocess, shutil, argparse

ROOT = Path(__file__).resolve().parents[1]
VERSION = json.loads((ROOT/'package.json').read_bytes())['version']
assert VERSION == '1.10.0'
RELAY = f'CodexRemote-Relay-v{VERSION}.sh'
GUIDE = '中继部署教程.html'
NAMES = ['LICENSE','THIRD_PARTY_NOTICES.md'] + ['licenses/'+n+'.txt' for n in
    'v1.8.0-MIT Apache-2.0 detect-libc-Apache-2.0 jsQR-Apache-2.0 MPL-2.0 native-dependencies qrcode-MIT WebRTC-notices webrtc-sdk-MIT ws-MIT'.split()]
TOOL = ['scripts/relay-setup.cjs','scripts/relay-setup.cmd','dist/'+RELAY,'dist/'+GUIDE]
BRIDGE = ['server.js','pair.html','index.html','qrcode.js','codex-icon.png','codex-cloud.png',
          'lib/config.js','lib/artifacts.js','lib/thread-store.js','shared/relay-protocol.js','docs/relay.md','relay/README.md',
          'package.json','package-lock.json']
BRIDGE += ['docs/images/relay-'+n+'.png' for n in ('steps','desktop','phone')]
BRIDGE += ['desktop/connection/'+n+'.js' for n in
           'connection-manager desktop-follow device-auth pairing-code pairing-ui relay-client relay-e2e relay-guide sse-resume webrtc-transport'.split()]
SKILL = ['SKILL.md','start.cmd','start-parallel.cmd','start.cjs'] + ['references/'+s+'.md' for s in
         'connection-architecture reconnect-and-session-resume troubleshooting webrtc-pairing-protocol'.split()]
MODULES = {
    'ws': ['index.js','LICENSE']+['lib/'+n+'.js' for n in
           'buffer-util constants event-target extension limiter permessage-deflate receiver sender stream subprotocol validation websocket-server websocket'.split()],
    'node-datachannel':['LICENSE']+['dist/cjs/lib/'+n+'.cjs' for n in
           'datachannel-stream index node-datachannel websocket-server websocket'.split()],
    '@node-datachannel/win32-x64-msvc':['node_datachannel.node'],
    'detect-libc':['LICENSE']+['lib/'+n+'.js' for n in 'detect-libc elf filesystem process'.split()],
    'jsqr':['LICENSE','dist/jsQR.js'],
}

def sha(f): return hashlib.sha256(f.read_bytes()).hexdigest()
def validate_deps():
    lock=json.loads((ROOT/'package-lock.json').read_bytes())['packages']
    for name, files in MODULES.items():
        base='node_modules/'+name
        package=json.loads((ROOT/base/'package.json').read_bytes())
        if package['name']!=name or package['version']!=lock[base]['version']:raise ValueError(name)
        for part in ['package.json']+files: yield base+'/'+part
    if sha(ROOT/'node_modules/@node-datachannel/win32-x64-msvc/node_datachannel.node')!='0e42570b87cd1d657f619640b179c96268683b6b0f213b1ccffb91f5e7bf1f63':raise ValueError('unexpected WebRTC binary')
    if sha(ROOT/'node_modules/jsqr/dist/jsQR.js')!='bc40c8a15196236b2314db0856f72ca0b49980cd5413b8c852a7349f5fee0859':raise ValueError('unexpected jsQR bundle')

def data(source):
    if isinstance(source,bytes):return source
    p=ROOT/source
    if not p.resolve().is_relative_to(ROOT) or p.is_symlink():raise ValueError(source)
    raw=p.read_bytes()
    if p.suffix not in ['.png','.node']:
        raw=raw.replace(b'\r\n',b'\n')
        if p.suffix in ['.cmd','.vbs']:raw=raw.replace(b'\n',b'\r\n')
        if re.search(rb'(?i)C:[/\\]Users[/\\]|-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----|github_pat_|gh[pousr]_[a-zA-Z0-9]{30,}|CR2\.[a-zA-Z0-9_-]{60,}',raw):raise ValueError(source)
    return raw

def write_zip(dest, folder, pairs):
    if dest.exists():raise FileExistsError(dest)
    entries={folder+'/'+name:src for name,src in pairs}
    if len(entries)!=len(pairs) or len(set(s.lower() for s in entries))!=len(entries):raise ValueError('duplicate outputs')
    with ZipFile(dest,'x',compression=ZIP_DEFLATED,compresslevel=9) as z:
        for name,src in sorted(entries.items()):
            info=ZipInfo(name,(2026,12,28,0,0,0)); info.create_system=3
            info.external_attr=(0o100755 if name.endswith('.sh') else 0o100644)<<16
            z.writestr(info,data(src),compress_type=ZIP_DEFLATED,compresslevel=9)
    with ZipFile(dest) as z:
        if z.testzip() or any(z.read(name)!=data(src) for name,src in entries.items()):raise ValueError('ZIP mismatch')
    print(dest.name,len(entries),dest.stat().st_size,sha(dest))

def shortcut(where, name):
    target=(where+name+'.cmd').replace('/','\\')
    cmd=f"""@echo off
setlocal EnableExtensions DisableDelayedExpansion
if /i "%~1"=="-Check" goto check
if /i "%~1"=="--check" goto check
if not "%~1"=="" exit /b 2
call "%~dp0{target}"
exit /b %errorlevel%
:check
call "%~dp0{target}" -Check
exit /b %errorlevel%
"""
    return cmd.replace('\n','\r\n').encode()

def setup(mode, pairs):
    plugin=mode=='plugin'
    base='plugins/codex-mobile/' if plugin else ''
    root=base+'skills/codex-mobile/' if plugin else 'codex-mobile/'
    content=[(root+n,src) for n,src in pairs]
    if plugin:
        content += [('.agents/plugins/marketplace.json','scripts/marketplace.json'),
                    (base+'.codex-plugin/plugin.json','scripts/plugin.json'),
                    (base+'assets/codex-cloud.png','codex-cloud.png'),(base+'assets/codex-icon.png','codex-icon.png'),
                    (base+'LICENSE','LICENSE'),(base+'licenses/v1.8.0-MIT.txt','licenses/v1.8.0-MIT.txt')]
    content += [('install.cmd','scripts/install-desktop.cmd'),('install-desktop.cjs','scripts/install-desktop.cjs'),
                ('LICENSE','LICENSE'),('licenses/v1.8.0-MIT.txt','licenses/v1.8.0-MIT.txt'),('安装说明.txt','scripts/install-guide.txt')]
    content += [(n+'.cmd',shortcut(root,n)) for n in ('start','start-parallel','relay-setup')]
    entries={n:hashlib.sha256(data(src)).hexdigest() for n,src in content}
    manifest={'version':VERSION,'mode':mode,'files':entries}
    return content+[('setup-files.json',(json.dumps(manifest,ensure_ascii=False,sort_keys=True,indent=2)+'\n').encode())]

def main():
    parser=argparse.ArgumentParser(); parser.add_argument('output',type=Path);args=parser.parse_args()
    dest=args.output.resolve();dest.mkdir(parents=True,exist_ok=True)
    if any(dest.iterdir()):raise ValueError('Select an empty output directory')
    subprocess.run(['node','scripts/bundle-relay.js'],cwd=ROOT,check=True)
    # Resolve source links in the offline security notice against this release, not a moving branch.
    security=re.sub(rb'\]\((?!https://)',f'](https://github.com/1720491553-web/codex-mobile/blob/v{VERSION}/'.encode(),data('SECURITY.md'))
    bridge=BRIDGE+list(validate_deps());common=[(name,name) for name in NAMES]+[(Path(name).name,name) for name in TOOL]+[('SECURITY.md',security)]
    skill=[(name,'skills/codex-mobile/'+name) for name in SKILL]
    desktop=common+skill+[('bridge/'+n,n) for n in bridge]
    write_zip(dest/f'codex-mobile-skill-v{VERSION}.zip','CodexRemote-Skill',setup('skill',desktop))
    write_zip(dest/f'codex-mobile-plugin-v{VERSION}.zip','CodexRemote-Plugin',setup('plugin',desktop))
    write_zip(dest/f'CodexRemote-v{VERSION}-windows.zip','CodexRemote',common+[(n,n) for n in bridge]+[('skills/codex-mobile/'+n,s) for n,s in skill]+[('start-bridge.vbs','start-bridge.vbs')]+[(n+'.cmd',shortcut('skills/codex-mobile/',n)) for n in ('start','start-parallel')])
    write_zip(dest/f'CodexRemote-Relay-v{VERSION}.zip','CodexRemote-Relay',[(Path(n).name,n) for n in TOOL]+[('SECURITY.md',security),('LICENSE','LICENSE'),('licenses/ws-MIT.txt','licenses/ws-MIT.txt'),('licenses/v1.8.0-MIT.txt','licenses/v1.8.0-MIT.txt')])
    for name in (RELAY,GUIDE):shutil.copyfile(ROOT/'dist'/name,dest/name)
if __name__=='__main__':main()

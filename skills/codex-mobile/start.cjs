'use strict';
// The release Skill carries the bridge. In a source checkout use the repository root.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const env = process.env;
const release = '1.10.0';
const base = fs.existsSync(path.join(__dirname, 'bridge')) ? path.join(__dirname, 'bridge') : path.resolve(__dirname, '..', '..');

function port(name, defaults) {
  const value = Number(env[name] || defaults);
  if (!Number.isInteger(value) || value < 1 || value > 65535) throw new Error(name + ' 端口无效');
  return value;
}
function configureParallel(settings) {
  // Never reuse a legacy deployment's ports or state, including inherited overrides.
  if (!settings.LOCALAPPDATA || !path.isAbsolute(settings.LOCALAPPDATA)) throw new Error('请用本人的 Windows 账户运行并行启动器。');
  settings.CODEX_MOBILE_PORT = '8797';
  settings.CODEX_MOBILE_PAIR_PORT = '8798';
  settings.CODEX_MOBILE_DATA = path.join(settings.LOCALAPPDATA, 'CodexRemote', 'bridge-v2-parallel');
}
function openPairPage(pair) {
  const url = 'http://127.0.0.1:' + pair + '/pair';
  console.log('请在这台电脑上使用新版配对页 ' + url);
  if (process.platform !== 'win32' || !process.argv.includes('--open')) return;
  const opener = path.join(env.SystemRoot || 'C:\\Windows', 'System32', 'rundll32.exe');
  const browser = require('node:child_process').spawn(opener, ['url.dll,FileProtocolHandler', url], { windowsHide:true, stdio:'ignore', shell:false });
  browser.on('error', () => console.log('无法打开默认浏览器，请手动打开上面的本机地址。'));
  browser.unref();
}
async function main() {
  const parallel = process.argv.includes('--parallel');
  if (parallel) configureParallel(env);
  const api = port('CODEX_MOBILE_PORT', 8787), pair = port('CODEX_MOBILE_PAIR_PORT', 8788);
  if (api === pair) throw new Error('服务和配对页需要使用不同端口。');
  for (const file of ['server.js', 'lib/config.js', 'lib/artifacts.js', 'lib/thread-store.js', 'pair.html', 'index.html', 'qrcode.js', 'codex-icon.png', 'codex-cloud.png', 'docs/relay.md','relay/README.md','desktop/connection/relay-guide.js','docs/images/relay-steps.png','docs/images/relay-desktop.png','docs/images/relay-phone.png', 'shared/relay-protocol.js','desktop/connection/connection-manager.js','desktop/connection/pairing-ui.js','desktop/connection/webrtc-transport.js','desktop/connection/pairing-code.js','desktop/connection/device-auth.js','desktop/connection/relay-client.js','desktop/connection/relay-e2e.js','desktop/connection/sse-resume.js','desktop/connection/desktop-follow.js']) {
    if (!fs.existsSync(path.join(base, file))) throw new Error('缺少 ' + file + '，请完整解压电脑端 Skill。');
  }
  try {
    const { DatabaseSync } = require('node:sqlite');
    const db = new DatabaseSync(':memory:');
    db.prepare('SELECT 1').get(); db.close();
  } catch { throw new Error('请安装支持内置 SQLite 的 Node.js 24.x。'); }
  const load = require('node:module').createRequire(path.join(base,'server.js'));
  for (const name of ['node-datachannel','ws','jsqr','detect-libc']) {
    try { load(name); } catch { throw new Error('无法加载 ' + name + '。请使用 Windows x64 和完整 Skill，源码用户需先运行 npm ci --ignore-scripts。'); }
  }
  if (process.argv.includes('--check') || process.argv.includes('-Check')) {
    console.log('OK · Codex 远程 '+release+' · WebRTC · WSS + E2E v1 · jsQR · Node ' + process.version + ' · SQLite · 服务 '+api+' · 配对 '+pair+' · 桥接文件齐全。未启动服务。');
    return;
  }
  if (parallel) console.log('独立运行新版桥接。保留旧版进程和配对数据。请勿在两个桥接中同时编辑同一对话。');
  let response;
  try {
    response = await fetch('http://127.0.0.1:' + api + '/health', { redirect: 'error', signal: AbortSignal.timeout(2500) });
  } catch (e) {
    if (e.cause?.code !== 'ECONNREFUSED') throw new Error('端口检查失败。请核对现有服务和配置，不要重复启动。');
  }
  if (response) {
    const health = await response.json().catch(() => ({}));
    if (!response.ok || health.ok !== true || typeof health.ready !== 'boolean' || !Number.isInteger(health.pid)) throw new Error('端口已被其他服务占用。');
    if (health.version!==release || health.liveSync!==1) {
      console.log('检测到旧版或不支持实时同步的桥接。已保留原进程和配对数据。旧版跨网链接已停用。');
      if (!parallel) console.log('旧版仍有任务时，可双击同目录的 start-parallel.cmd，用独立端口和数据目录生成新版一次性连接码。');
      else console.log('独立端口被其他版本占用。请先检查 8797 端口的服务。');
      return;
    }
    console.log(health.ready ? '新版已在运行。' : '已有桥接正在初始化。');
    if (health.pairPort !== pair) throw new Error('配对端口与当前启动器不一致，请查看已有桥接窗口中的地址。');
    openPairPage(pair);
    return;
  }
  if (!env.CODEX_MOBILE_DATA) env.CODEX_MOBILE_DATA = path.join(env.LOCALAPPDATA || os.homedir(), 'CodexRemote', 'bridge');
  const { createBridge } = require(path.join(base, 'server.js'));
  await createBridge().start();
  console.log('请保留此窗口。等页面显示「电脑已就绪」后，用手机扫码或粘贴一次性连接码。');
  openPairPage(pair);
}
module.exports = { configureParallel };
if (require.main === module) main().catch(e => { console.error('启动失败', e.message); process.exitCode = 1; });

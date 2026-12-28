'use strict';
// The release Skill carries the bridge. In a source checkout use the repository root.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const env = process.env;
const base = fs.existsSync(path.join(__dirname, 'bridge')) ? path.join(__dirname, 'bridge') : path.resolve(__dirname, '..', '..');

function port(name, defaults) {
  const value = Number(env[name] || defaults);
  if (!Number.isInteger(value) || value < 1 || value > 65535) throw new Error(name + ' 端口无效');
  return value;
}
async function main() {
  const api = port('CODEX_MOBILE_PORT', 8787), pair = port('CODEX_MOBILE_PAIR_PORT', 8788);
  if (api === pair) throw new Error('服务和配对页需要使用不同端口。');
  for (const file of ['server.js', 'lib/config.js', 'lib/thread-store.js', 'pair.html', 'index.html', 'qrcode.js', 'codex-icon.png', 'codex-cloud.png']) {
    if (!fs.existsSync(path.join(base, file))) throw new Error('缺少 ' + file + '，请完整解压电脑端 Skill。');
  }
  try {
    const { DatabaseSync } = require('node:sqlite');
    const db = new DatabaseSync(':memory:');
    db.prepare('SELECT 1').get(); db.close();
  } catch { throw new Error('请安装支持内置 SQLite 的 Node.js 24.x。'); }
  if (process.argv.includes('--check') || process.argv.includes('-Check')) {
    console.log('OK · Node ' + process.version + ' · SQLite · 桥接文件齐全。未启动服务。');
    return;
  }
  const page = 'http://127.0.0.1:' + pair + '/pair';
  let response;
  try {
    response = await fetch('http://127.0.0.1:' + api + '/health', { redirect: 'error', signal: AbortSignal.timeout(2500) });
  } catch (e) {
    if (e.cause?.code !== 'ECONNREFUSED') throw new Error('端口检查失败。请核对现有服务和配置，不要重复启动。');
  }
  if (response) {
    const health = await response.json().catch(() => ({}));
    if (!response.ok || health.ok !== true || typeof health.ready !== 'boolean' || !Number.isInteger(health.pid)) throw new Error('端口已被其他服务占用。');
    console.log(health.ready ? '已在运行。' : '已有桥接正在初始化。', '请使用现有服务的配对页，默认地址为 ' + page);
    return;
  }
  if (!env.CODEX_MOBILE_DATA) env.CODEX_MOBILE_DATA = path.join(env.LOCALAPPDATA || os.homedir(), 'CodexRemote', 'bridge');
  const { createBridge } = require(path.join(base, 'server.js'));
  await createBridge().start();
  console.log('请保留此窗口，在本机浏览器打开 ' + page);
}
main().catch(e => { console.error('启动失败', e.message); process.exitCode = 1; });

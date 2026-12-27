'use strict';

const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const os = require('node:os');

const defaultNames = { userName: '我', appName: 'Codex 远程' };
const modelPattern = /^[a-zA-Z0-9][a-zA-Z0-9._:/+-]{0,159}$/;
const effortPattern = /^[a-zA-Z][a-zA-Z0-9_-]{0,39}$/;

function localPaths(root, env = process.env) {
  const codexHome = path.resolve(env.CODEX_HOME || path.join(os.homedir(), '.codex'));
  const dataDir = path.resolve(env.CODEX_MOBILE_DATA || root);
  const bin = path.join(env.LOCALAPPDATA || os.homedir(), 'Programs', 'OpenAI', 'Codex', 'bin', 'codex.exe');
  const executable = env.CODEX_MOBILE_BIN || (fs.existsSync(bin) ? bin : process.platform === 'win32' ? 'codex.exe' : 'codex');
  const cwd = path.resolve(env.CODEX_MOBILE_CWD || path.join(os.homedir(), 'CodexWorkspace'));
  return { codexHome, dataDir, executable, cwd };
}

function writeAtomic(file, value) {
  const tmp = file + '.' + process.pid + '.' + crypto.randomBytes(6).toString('hex') + '.tmp';
  try {
    fs.writeFileSync(tmp, value, { encoding: 'utf8', mode: 0o600, flag: 'wx' });
    fs.renameSync(tmp, file);
  } finally { try { fs.unlinkSync(tmp); } catch {} }
}

function loadState(file, cwd) {
  // A damaged file must never be overwritten with a new pairing key at startup.
  const old = fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, 'utf8').replace(/^\uFEFF/, '')) : {};
  if (!old || typeof old !== 'object' || Array.isArray(old)) throw new Error('state.json 格式无效，请从备份恢复');
  if (!old.cwd || !fs.existsSync(old.cwd) || !fs.statSync(old.cwd).isDirectory()) {
    fs.mkdirSync(cwd, { recursive: true });
    old.cwd = cwd;
  }
  const state = {
    currentThreadId: null, threads: [], threadFiles: {}, ...old,
    token: old.token || crypto.randomBytes(32).toString('hex'),
    userName: old.userName || defaultNames.userName, appName: old.appName || defaultNames.appName,
    defaultModel: old.defaultModel || (old.currentThreadId ? '' : old.model) || '',
    defaultEffort: old.defaultEffort || (old.currentThreadId ? '' : old.effort) || 'medium',
  };
  if (!Array.isArray(state.threads)) state.threads = [];
  if (!state.threadFiles || typeof state.threadFiles !== 'object') state.threadFiles = {};
  if (!state.currentThreadId || !state.model) state.model = state.defaultModel;
  if (!state.currentThreadId || !state.effort) state.effort = state.defaultEffort;
  return state;
}

function rootToml(text) {
  // Desktop defaults live above the first TOML table. Never edit a project's model or provider.
  const first = text.search(/^[ \t]*\[/m);
  return first < 0 ? [text, ''] : [text.slice(0, first), text.slice(first)];
}
function readDefaults(file) {
  const [root] = rootToml(fs.readFileSync(file, 'utf8').replace(/^\uFEFF/, ''));
  return {
    model: root.match(/^[ \t]*model[ \t]*=[ \t]*["']([^"'\r\n]+)["']/m)?.[1] || null,
    effort: root.match(/^[ \t]*model_reasoning_effort[ \t]*=[ \t]*["']([^"'\r\n]+)["']/m)?.[1] || null,
  };
}
function writeDefaults(file, { effort, model }) {
  if (model && !modelPattern.test(model) || effort && !effortPattern.test(effort)) throw new Error('无效的模型或思考强度');
  const existed = fs.existsSync(file);
  const original = existed ? fs.readFileSync(file, 'utf8') : '';
  const bom = original.startsWith('\uFEFF') ? '\uFEFF' : '';
  const newline = original.includes('\r\n') ? '\r\n' : '\n';
  let [head, tables] = rootToml(original.slice(bom.length));
  for (const [key, value] of [['model_reasoning_effort', effort], ['model', model]]) {
    if (!value) continue;
    const line = new RegExp('^([ \\t]*' + key + '[ \\t]*=[ \\t]*)(?:"[^"\\r\\n]*"|\'[^\'\\r\\n]*\')([ \\t]*(?:#[^\\r\\n]*)?)$', 'm');
    if (line.test(head)) head = head.replace(line, (_, prefix, suffix) => prefix + JSON.stringify(value) + suffix);
    else if (new RegExp('^[ \\t]*' + key + '[ \\t]*=', 'm').test(head)) throw new Error('无法安全更新 config.toml 中的 ' + key);
    else head = key + ' = ' + JSON.stringify(value) + newline + head;
  }
  const next = bom + head + tables;
  if (next === original) return;
  fs.mkdirSync(path.dirname(file), { recursive: true });
  if (existed) {
    if (fs.readFileSync(file, 'utf8') !== original) throw new Error('电脑端设置已变化，请刷新后再试');
    writeAtomic(file + '.bak-mobile', original);
  }
  writeAtomic(file, next);
}

function remoteAddress(dataDir, env = process.env) {
  try {
    let value = env.CODEX_MOBILE_REMOTE_URL;
    if (!value) {
      const fixed = path.join(dataDir, 'remote-fixed-url.txt');
      value = fs.readFileSync(fs.existsSync(fixed) ? fixed : path.join(dataDir, 'remote-url.txt'), 'utf8');
    }
    const url = new URL(value.trim());
    if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash || url.pathname !== '/') return '';
    return url.origin;
  } catch { return ''; }
}
module.exports = { localPaths, loadState, writeAtomic, readDefaults, writeDefaults, remoteAddress, defaultNames, modelPattern, effortPattern };

'use strict';
// node tests/android/run-pairing.js. No running bridge, device, token or model required.
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const qrcode = require('../../qrcode');
const root = path.resolve(__dirname, '../..');
const src = path.join(root, 'android/java/com/xiaoyu/codexmobile');
const bundled = path.join(root, 'toolchain/jdk');
const home = process.env.JAVA_HOME || (fs.existsSync(bundled) && path.join(bundled, fs.readdirSync(bundled).find(x => x.startsWith('jdk')) || ''));
const zxing = process.env.ZXING_JAR || path.join(root, 'toolchain/zxing-core.jar');
const tool = name => home ? path.join(home, 'bin', name + (process.platform === 'win32' ? '.exe' : '')) : name;
const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'codex-remote-pair-'));
const run = (name, args) => execFileSync(tool(name), args, {stdio:'inherit', windowsHide:true});
try {
  const samples = ['http://192.168.1.11:8787', 'https://example-1234567890123456789012.serveousercontent.com'].map((origin, i) => {
    const url = origin + '/?t=demo123456789abcde123456';
    const qr = qrcode(0, 'M'); qr.addData(url); qr.make();
    const matrix = [url], n = qr.getModuleCount();
    for (let y=0; y<n; y++) matrix.push(Array.from({length:n}, (_,x) => qr.isDark(y,x) ? '1' : '0').join(''));
    const file = path.join(temp, 'qr-' + i + '.txt');
    fs.writeFileSync(file, matrix.join('\n'));
    return file;
  });
  run('javac', ['--release','8','-encoding','UTF-8','-cp',zxing,'-d',temp,path.join(src,'PairingLink.java'),
    path.join(src,'PairingQr.java'),path.join(__dirname,'PairingCheck.java')]);
  run('java', ['-cp',temp+path.delimiter+zxing,'com.xiaoyu.codexmobile.PairingCheck',...samples]);
} finally {
  if (path.dirname(temp) === path.resolve(os.tmpdir()) && path.basename(temp).startsWith('codex-remote-pair-'))
    fs.rmSync(temp, {recursive:true,force:true});
}

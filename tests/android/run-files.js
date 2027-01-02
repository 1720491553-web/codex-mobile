'use strict';
// Run pure Java file checks without Android, a phone, a network, or a signing key.
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const root = path.resolve(__dirname, '../..');
const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'codex-remote-files-'));
function run(name, args) {
  const exe = name + (process.platform === 'win32' ? '.exe' : '');
  const command = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', exe) : exe;
  execFileSync(command, args, { stdio: 'inherit', windowsHide: true });
}
try {
  run('javac', ['--release', '17', '-encoding', 'UTF-8', '-d', temp,
    path.join(root, 'android/java/com/xiaoyu/codexmobile/AnswerStream.java'), path.join(__dirname,'AnswerStreamChecks.java'),
    path.join(root, 'android/java/com/xiaoyu/codexmobile/EffortStops.java'), path.join(__dirname,'EffortChecks.java'),
    path.join(root, 'android/java/com/xiaoyu/codexmobile/ArtifactIndex.java'),path.join(__dirname,'ArtifactChecks.java'),
    path.join(root, 'android/java/com/xiaoyu/codexmobile/FileContent.java'), path.join(__dirname, 'FileChecks.java'),
    path.join(root, 'android/java/com/xiaoyu/codexmobile/PendingTasks.java'), path.join(__dirname, 'PendingChecks.java'),
    path.join(root, 'android/java/com/xiaoyu/codexmobile/LiveCursor.java'), path.join(__dirname,'LiveCursorChecks.java')]);
  run('java', ['-cp', temp, 'com.xiaoyu.codexmobile.AnswerStreamChecks']);
  run('java', ['-cp', temp, 'com.xiaoyu.codexmobile.EffortChecks']);
  run('java', ['-cp', temp, 'com.xiaoyu.codexmobile.ArtifactChecks']);
  run('java', ['-cp', temp, 'com.xiaoyu.codexmobile.LiveCursorChecks']);
  run('java', ['-cp', temp, 'com.xiaoyu.codexmobile.PendingChecks']);
  run('java', ['-cp', temp, 'com.xiaoyu.codexmobile.FileChecks']);
} finally {
  if (path.dirname(temp) === path.resolve(os.tmpdir()) && path.basename(temp).startsWith('codex-remote-files-')) {
    fs.rmSync(temp, { recursive: true, force: true });
  }
}

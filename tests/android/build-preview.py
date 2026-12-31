"""Windows-only isolated UI smoke test build. No account, pairing, Internet or release key."""
from pathlib import Path
import os
import re
import shutil
import subprocess as sp
import tempfile

here = Path(__file__).resolve().parent
root = here.parent.parent
tc = root / 'toolchain'
jdk = Path(os.environ['JAVA_HOME']) if 'JAVA_HOME' in os.environ else sorted((tc / 'jdk').glob('jdk*'))[-1]
bt = Path(os.environ.get('ANDROID_BUILD_TOOLS', tc / 'bt/android-14'))
android = Path(os.environ.get('ANDROID_JAR', tc / 'plat/android-34-ext12/android.jar'))
zxing = Path(os.environ.get('ZXING_JAR', tc / 'zxing-core.jar'))
out = root / 'android/build/offline'
out.mkdir(exist_ok=True, parents=True)
qa = Path(os.environ.get('CODEX_OFFLINE_TEST_KEY', out / 'offline-key.jks'))
if qa.name != 'offline-key.jks':
    raise ValueError('Use only the separate offline test key')
if not qa.exists():
    sp.run([jdk / 'bin/keytool.exe', '-genkeypair', '-keystore', qa, '-storepass', 'android', '-keypass', 'android',
            '-alias', 'offline', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '365', '-dname', 'CN=Local Offline UI'], check=True)

def replace(source, start, end, body=''):
    i = source.index(start)
    j = source.index(end, i + len(start))
    return source[:i] + body + '\n' + source[j:]

with tempfile.TemporaryDirectory(prefix='test-', dir=out) as temp:
    work = Path(temp)
    shutil.copyfile(root/'LICENSE',work/'LICENSE')
    shutil.copytree(root/'licenses',work/'licenses')
    src = work / 'android'
    for folder in ('java', 'res'):
        shutil.copytree(root / 'android' / folder, src / folder, ignore=shutil.ignore_patterns('*.bak'))
    script = work / 'build-android.ps1'
    shutil.copy2(root / script.name, script)
    xml = (root / 'android/AndroidManifest.xml').read_text(encoding='utf-8-sig')
    xml = re.sub(r'<uses-permission[^>]+/>', '', xml)
    xml = xml.replace('android:label="@string/app_name"', 'android:label="Codex Offline UI"')
    (src / 'AndroidManifest.xml').write_text(xml, encoding='utf-8')
    main = src / 'java/com/xiaoyu/codexmobile/MainActivity.java'
    s = main.read_text(encoding='utf-8-sig').replace('getResources().getDisplayMetrics().widthPixels', 'testWidth()')
    s = replace(s, '        DeviceProfile profile = DeviceProfile.load(prefs);', '    @Override protected void onResume', '        offlineScreen(); }')
    s = replace(s, '    private void startSse() {', '    private void routeChanged(')
    s = replace(s, '    private void downloadToDevice(String url, String name) {', '    private void loadImage(')
    s = replace(s, '    private void apiGet(', '    private static String readAll(', (here / 'OfflineScreens.java.inc').read_text(encoding='utf-8-sig'))
    if any(k in s for k in ('connection.open(', 'new URL(', 'dm.enqueue(')) or 'android.permission.INTERNET' in xml:
        raise ValueError('Real network code found')
    # Demo addresses and metrics exist only in the permission-free QA build.
    s = s.replace('connection!=null && connection.device.legacyRelay;', 'getIntent().getBooleanExtra("oldRelay",false);')
    s = s.replace('connection.device.relay : "";', 'connection.device.relay : "https://relay.example.org";')
    s = s.replace('cm==null?"等待连接":cm.label()', 'cm==null?(!online?"连接失败":connectionMode()==3?(legacyRelay()?"旧中继 · 未端到端加密":"端到端加密中继"):connectionMode()==2?"WebRTC 直连":"局域网直连"):cm.label()')
    s = s.replace('!online||cm==null||cm.latency<0?', '!online?"等待测量":cm==null?(connectionMode()==3?"86 ms":"12 ms"):cm.latency<0?')
    s = s.replace('cm==null?"正在检测网络":cm.network()', 'cm==null?(connectionMode()==3?"移动数据":"Wi-Fi · 同一网段"):cm.network()')
    s = s.replace('cm==null?"":cm.address()', 'cm==null?(connectionMode()==3?relayOrigin():"demo.example.org"):cm.address()')
    s = s.replace('cm==null?"暂不可用":cm.device.legacy', 'cm==null?"示例设备":cm.device.legacy')
    s = s.replace('String ping=responseAt==0?', 'String ping=cm==null&&online?"不到 1 秒前":responseAt==0?')
    s = s.replace('String flow=!online?', 'String flow=cm==null&&online?"实时推送":!online?')
    main.write_text(s, encoding='utf-8')
    env = dict(os.environ, CODEX_MOBILE_STORE_PASS='android', CODEX_MOBILE_KEY_PASS='android')
    sp.run([shutil.which('pwsh') or 'powershell', '-NoProfile', '-File', script, '-TestPackage', '-Jdk', jdk,
            '-BuildTools', bt, '-AndroidJar', android, '-Zxing', zxing, '-Keystore', qa, '-KeyAlias', 'offline'], check=True, env=env)
    apk = next((src / 'build').glob('*-qa.apk'))
    info = sp.check_output([bt / 'aapt.exe', 'dump', 'badging', apk])
    if b"name='com.xiaoyu.codexmobile.qa'" not in info.splitlines()[0] or b'uses-permission:' in info:
        raise ValueError('Not an isolated preview')
    shutil.copyfile(apk, out / 'preview.apk')
    print('Offline preview verified, no permissions')

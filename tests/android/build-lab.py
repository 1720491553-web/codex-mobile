"""Build a narrow-network test APK with a synthetic activity, no private production keys, real endpoint or task submissions."""
from pathlib import Path
import os,sys,shutil,subprocess as sp,tempfile,re
root=Path(__file__).resolve().parents[2]
out=root/'android/build/lab';out.mkdir(parents=True,exist_ok=True)
port=int(sys.argv[1]);assert 1024<port<65536
key=Path(os.environ.get('CODEX_OFFLINE_TEST_KEY',root/'android/build/offline/offline-key.jks'))
assert key.name=='offline-key.jks' and key.is_file(), 'Create offline preview first'
with tempfile.TemporaryDirectory(dir=out) as folder:
 work=Path(folder)
 shutil.copyfile(root/'LICENSE',work/'LICENSE')
 shutil.copytree(root/'licenses',work/'licenses')
 rel=Path('android/java/com/xiaoyu/codexmobile'); src=work/rel;src.mkdir(parents=True)
 shutil.copytree(root/'android/res',work/'android/res')
 for name in ('PairingCode','PairingLink','DeviceProfile','PendingTasks','RemoteTransport','RelayEnvelope','HttpTransport','WebRtcTransport','ConnectionManager','NetworkMonitor'):
  text=(root/rel/(name+'.java')).read_text('utf8')
  if name=='PairingCode':text=text.replace('return a==10 ||','return ip.equals("127.0.0.1") || a==10 ||')
  if name=='HttpTransport':text=text.replace('URL url=new URL(origin+path);','if (!(origin.startsWith("http://127.0.0.1:") || origin.startsWith("https://127.0.0.1:"))) throw new IOException(); URL url=new URL(origin+path);')
  if name=='HttpTransport':text=text.replace('URL url=new URL(origin+route);','if (!origin.startsWith("https://127.0.0.1:"))throw new IOException(); URL url=new URL(origin+route);')
  (src/(name+'.java')).write_bytes(text.encode())
 live=os.environ.get('CODEX_LAB_LIVE')
 if live:
  assert live in ('lan','p2p','relay')
  for name in ('PairingActivity','ScanActivity','PairingQr','Glyph','SystemBars','DeviceDownloads','FileContent','CaptureProvider','LiveCursor','ArtifactIndex','ProgressService','EffortSlider','EffortStops','GlassSurface','GlassTabs','OfflineChat','AnswerStream'):
   shutil.copyfile(root/rel/(name+'.java'),src/(name+'.java'))
  test=(root/rel/'MainActivity.java').read_text('utf-8-sig')
  block=(root/'tests/android/LiveDraw.java.inc').read_text('utf8').replace('LAB_PORT',str(port)).replace('LAB_TRANSPORT',live)
  test=test[:test.index('        DeviceProfile profile = DeviceProfile.load(prefs);')]+'        startLab();\n    }\n'+block+test[test.index('    @Override protected void onResume'):]
  test=test[:test.index('    private void apiPost(')]+'''    private void apiPost(String path, JSONObject body, JsonCb cb) { throw new AssertionError("No business writes in draw lab"); }
'''+test[test.index('    private void request(String method'):]
  test=test.replace('            byte[] payload = body == null ?', '''            if(body!=null || !(path.equals("/api/state") || path.equals("/api/threads") || path.startsWith("/api/events?poll=1"))) throw new java.io.IOException();
            byte[] payload = body == null ?''')
  test=test.replace('                    lastWire=nowMs(); lastResponseAt=lastWire;','''                    long stall=labPause-nowMs();if(stall>0)Thread.sleep(stall);
                    lastWire=nowMs(); lastResponseAt=lastWire;''')
  test=re.sub(r'"/api/(?:send|switch|new|stop|archive|rename|settings|upload)"','"disabled"',test)
  assert 'Thread.sleep(stall)' in test and 'startLab();' in test
 else:
  test=(root/'tests/android/TransportSmoke.java.inc').read_text('utf8').replace('LAB_PORT',str(port))
 assert '/api/send' not in test and '/api/switch' not in test and '/api/new' not in test
 (src/'MainActivity.java').write_bytes(test.encode())
 manifest=(root/'android/AndroidManifest.xml').read_text('utf-8-sig')
 manifest=manifest[:manifest.index('        <provider')]+manifest[manifest.index('        <activity\n            android:name=".MainActivity"'):]
 manifest=manifest.replace('@string/app_name','Codex Transport Lab')
 manifest=re.sub(r'    <uses-permission android:name="android.permission.(?:CAMERA|WRITE_EXTERNAL_STORAGE)"[^>]+/>','',manifest)
 if os.environ.get('CODEX_LAB_HTTPS'):
  manifest=manifest.replace('<application','<application android:networkSecurityConfig="@xml/lab_network"')
  res=work/'android/res';(res/'raw').mkdir(exist_ok=True);(res/'xml').mkdir(exist_ok=True)
  shutil.copyfile(Path(os.environ['CODEX_LAB_HTTPS'])/'root.crt',res/'raw/labroot.crt')
  (res/'xml/lab_network.xml').write_bytes(b'<network-security-config><base-config cleartextTrafficPermitted="true"><trust-anchors><certificates src="@raw/labroot"/></trust-anchors></base-config></network-security-config>')
 (work/'android/AndroidManifest.xml').write_bytes(manifest.encode())
 script=(root/'build-android.ps1').read_text('utf-8-sig').replace("$package += '.test'","$package += '.lab'")
 (work/'build-android.ps1').write_bytes(script.encode())
 env=dict(os.environ,CODEX_MOBILE_STORE_PASS='android',CODEX_MOBILE_KEY_PASS='android')
 sp.run([shutil.which('pwsh') or 'powershell','-NoProfile','-File',work/'build-android.ps1','-TestPackage','-Keystore',key,'-KeyAlias','offline','-Abi','x86_64'],env=env,check=True)
 apk=next((work/'android/build').glob('*-qa.apk'))
 badging=sp.check_output([Path(env['ANDROID_BUILD_TOOLS'])/'aapt.exe','dump','badging',apk]);assert b"name='com.xiaoyu.codexmobile.lab'" in badging.splitlines()[0]
 shutil.copyfile(apk,out/'transport-lab.apk')

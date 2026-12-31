'use strict';
// Local management page. Never put pairing material in the address bar, history or logs.
(() => {
  const $ = id => document.getElementById(id);
  let current = null, epoch = 0, p2p = false, info, videoStream, scanTimer, scanVersion = 0;
  let refreshing = false, ready = false, deviceKey = '', ipKey = '';
  function note(message, warn = false) {
    $('note').textContent = message; $('note').className = warn ? 'warning' : '';
  }
  async function call(path, body) {
    const options = { cache: 'no-store', redirect: 'error' };
    if (body) Object.assign(options, { method: 'POST', headers: { 'content-type': 'application/json', 'x-codex-pair': '2' }, body: JSON.stringify(body) });
    let result;
    try { result = await (await fetch(path, options)).json(); } catch { throw new Error('无法联系本机桥接，请确认电脑端已启动。'); }
    if (!result.ok) throw new Error(result.error || '配对操作失败，请刷新页面。');
    return result;
  }
  function clear(reason) {
    current = null; stopCamera(); $('answer').value = ''; $('qrbox').textContent = reason;
    $('copy').disabled = $('cancel').disabled = $('apply').disabled = true;
    $('expiry').textContent = '一次有效，10 分钟后过期'; $('copyNote').textContent = '请勿分享二维码或连接码';
  }
  function clock() {
    if (!current) return;
    const seconds = Math.ceil((current.expiresAt - Date.now()) / 1000);
    if (seconds <= 0) { clear('已过期，请重新生成'); return; }
    $('expiry').textContent = '一次有效 · ' + Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0') + ' 后过期';
  }
  async function make(cancelOnly = false) {
    const ticket = ++epoch, last = current;
    clear(cancelOnly ? '已作废' : '正在准备连接码…'); note('');
    if (last) {
      try { await call('/connect/cancel', { sessionId: last.sessionId }); }
      catch (e) { if (ticket === epoch) { clear('未能确认作废'); note('无法确认旧码已作废，请勿分享。' + e.message, true); } return; }
    }
    if (!p2p) $('guide').textContent=$('relay').checked ? '此码包含中继地址。手机可选择局域网或确认通过中继配对。' : '手机和电脑接入同一网络，用手机扫码或粘贴连接码。';
    if (ticket !== epoch || cancelOnly) return;
    try {
      const result = await call('/connect/create', { ip: $('ip').value, p2p, stun: p2p && $('stun').checked, relay: !!info.remote && $('relay').checked });
      if (ticket !== epoch) { await call('/connect/cancel', { sessionId: result.sessionId }); return; }
      const qr = qrcode(0, result.code.length > 2180 ? 'L' : 'M'); qr.addData(result.code); qr.make();
      // Only the numeric vector paths from the bundled QR encoder are interpreted as markup.
      $('qrbox').innerHTML = qr.createSvgTag({ cellSize: 6, margin: 24, scalable: true });
      current = result; $('copy').disabled = $('cancel').disabled = false; $('apply').disabled = !p2p; clock();
    } catch (e) { if (ticket === epoch) { clear('请重新生成'); note(e.message || '无法生成二维码', true); } }
  }
  function renderDevices(devices) {
    const key = JSON.stringify(devices);
    if (key === deviceKey) return;
    deviceKey = key; $('devices').replaceChildren();
    if (!devices.length) $('devices').textContent = '还没有使用新版连接码配对的手机';
    for (const item of devices) {
      const row = document.createElement('div'), caption = document.createElement('span'), button = document.createElement('button');
      row.className = 'device'; caption.textContent = item.id + ' · ' + new Date(item.createdAt).toLocaleString('zh-CN');
      button.textContent = '撤销配对'; button.onclick = async () => {
        if (!confirm('撤销设备 ' + item.id + ' 的访问权限？')) return;
        try { await call('/connect/revoke', { id: item.id }); note('已撤销设备访问权限。'); await refresh(); }
        catch (e) { note(e.message, true); }
      };
      row.append(caption, button); $('devices').append(row);
    }
  }
  async function refresh() {
    if (refreshing) return;
    refreshing = true;
    const seen = current;
    try {
      info = await call('/pair-info');
      $('status').className = info.ready ? 'ready' : '';
      $('status').textContent = info.ready ? '电脑已就绪' : '正在启动 Codex';
      const key = JSON.stringify(info.ips);
      if (ipKey !== key) {
        const old = $('ip').value; ipKey = key; $('ip').replaceChildren();
        for (const entry of info.ips) {
          const option = document.createElement('option'); option.value = entry.address;
          option.textContent = entry.name + ' · ' + entry.address; $('ip').append(option);
        }
        if (info.ips.some(e => e.address === old)) $('ip').value = old;
        if (old && $('ip').value !== old && current) { await make(true); note('电脑地址已变化，核对网卡后重新生成。', true); }
      }
      const relay = info.relayStatus || {state:'off'};
      const encrypted = relay.e2e === 1 && !relay.legacy;
      const usable = relay.state === 'online' && !!info.remote && (encrypted || relay.legacy === true);
      $('relayCode').disabled = !usable;
      $('relayStatus').className = relay.legacy || (relay.state === 'online' && !usable) ? 'warning' : usable ? 'ready' : '';
      const security = relay.legacy ? '旧中继 · 未端到端加密，服务器可读取内容' : encrypted ? '端到端加密 v1' : '未确认加密版本，请更新电脑和服务器';
      if ($('relay').checked && !usable) {
        $('relay').checked=false;await make(true);note('中继已断开。待恢复后请重新生成含中继的连接码。',true);
      }
      const states = {off:'未启用中继',online:'中继已连接',connecting:'正在连接中继',retry:'中继连接失败，正在重试。请核对服务器版本、域名、证书和配置',invalid:'保存的配置无法读取，请重新导入'};
      $('relayStatus').textContent = (states[relay.state] || '请检查中继连接') + (relay.url ? ' · ' + security + ' · ' + relay.url : '');
      $('disconnectRelay').disabled = relay.state === 'off';
      if (relay.state !== 'off') $('rememberRelay').checked = relay.remember === true;
      $('legacyRelay').disabled = relay.state !== 'off';
      if (relay.state !== 'off') $('legacyRelay').checked = !!relay.legacy;
      $('rememberRelay').disabled = relay.state !== 'off' || $('legacyRelay').checked;
      $('relay').disabled = !usable;
      if (!usable) $('relay').checked = false;
      $('relayTip').textContent = info.remote ? '中继为 ' + info.remote + '。' + security + '。手机还须单独开启。' : '尚未配置 HTTPS 中继。默认只用直连。';
      $('stun').disabled = info.stun === false;
      if (info.stun === false) $('stun').checked = false;
      renderDevices(info.devices);
      if (current && seen === current && !info.pending.includes(current.sessionId)) {
        const success = info.accepted?.includes(current.sessionId);
        clear(success ? '已配对' : '连接码已失效');
        note(success ? '手机连接成功，连接码已作废。' : '连接码已失效，请重新生成。', !success);
      }
      if (!ready) { ready = true; if (!epoch) await make(); }
    } catch (e) {
      $('status').className = ''; $('status').textContent = '电脑离线'; note(e.message, true);
      if (seen && current === seen) clear('无法确认连接码状态');
    } finally { refreshing = false; }
  }
  function choose(value) {
    if (value === p2p) return;
    p2p = value; $('lan').setAttribute('aria-pressed', String(!value)); $('p2p').setAttribute('aria-pressed', String(value));
    $('returnBox').hidden = $('stunRow').hidden = !value;
    $('guide').textContent = value ? '用手机扫描电脑连接码，再把手机显示的回传码交给这台电脑。直连能否建立取决于两端网络。' : '在同一局域网里用手机扫码或粘贴连接码，确认电脑地址后连接。';
    return make();
  }
  $('lan').onclick = () => choose(false); $('p2p').onclick = () => choose(true);
  for (const id of ['stun','relay','ip']) $(id).onchange = () => make();
  $('renew').onclick = () => make(); $('cancel').onclick = () => make(true);
  $('copy').onclick = async () => {
    clock(); if (!current) return;
    const value = current.code; let copied = false;
    try { await navigator.clipboard.writeText(value); copied = true; } catch {
      const input = document.createElement('textarea'); input.value = value; input.readOnly = true;
      input.style.cssText = 'position:fixed;left:0;top:0;opacity:0'; document.body.append(input); input.select();
      try { copied = document.execCommand('copy'); } catch {} finally { input.remove(); $('copy').focus(); }
    }
    $('copyNote').textContent = copied ? '已复制，请在手机粘贴连接码。' : '复制失败，请用手机扫码或从图片识别。';
  };
  async function apply(value) {
    clock(); if (!p2p || !current || $('apply').disabled) return;
    if (!/^CR2\.[A-Za-z0-9_-]{8,4092}$/.test(value)) { note('请使用手机显示的完整回传码。', true); return; }
    const ticket = current; $('apply').disabled = true;
    try {
      await call('/connect/answer', { code: value, sessionId: ticket.sessionId });
      if (current !== ticket) return;
      stopCamera(); $('answer').value = ''; note('已收到手机回传码，正在尝试直连…');
    } catch (e) { if (current === ticket) { $('apply').disabled = false; note(e.message, true); } }
  }
  $('apply').onclick = () => apply($('answer').value.trim());
  function read(frame, w, h) {
    if (!w || !h) return '';
    const canvas = document.createElement('canvas'), scale = Math.min(1, 1800 / Math.max(w,h));
    canvas.width = Math.round(w * scale); canvas.height = Math.round(h * scale);
    const ctx = canvas.getContext('2d', { willReadFrequently: true }); ctx.drawImage(frame, 0, 0, canvas.width, canvas.height);
    const image = ctx.getImageData(0, 0, canvas.width, canvas.height);
    return jsQR(image.data, image.width, image.height)?.data || '';
  }
  $('relayCode').onclick = async () => {
    if ($('relayCode').disabled || !info?.remote) return;
    $('relay').checked=true; $('relayOptions').open=true;
    if (p2p) await choose(false); else await make();
    if (!current || !$('relay').checked) return;
    $('guide').textContent='本次连接码包含中继地址。手机不在同一局域网时，请在手机核对域名并勾选允许中继。无需手机回传码。';
    note('已生成含中继的连接码，请用自己的手机扫码。');
    $('qrbox').scrollIntoView?.({behavior:'smooth',block:'center'});
  };
  $('legacyRelay').onchange = () => {
    $('rememberRelay').disabled = $('legacyRelay').checked;
    if ($('legacyRelay').checked) $('rememberRelay').checked=false;
  };
  $('connectRelay').onclick = () => $('relayFile').click();
  $('relayFile').onchange = async () => {
    const file = $('relayFile').files[0]; $('relayFile').value = '';
    if (!file) return;
    try {
      if (file.size > 4096) throw new Error();
      const {version,url,secret} = JSON.parse(await file.text());
      const address = new URL(url);
      if (address.protocol!=='https:' || address.origin!==url || version!==1 || !/^[a-f0-9]{64}$/.test(secret)) throw new Error();
      const legacy = $('legacyRelay').checked;
      const mode = legacy ? '旧协议未端到端加密，服务器可读取会话、代码、命令与文件。仅本次启用。' : '启用端到端加密 v1。不支持时将停止连接，不会降级。';
      if (!confirm('请核对自建服务器地址 ' + address.origin + '。' + mode + '确认连接？')) return;
      if ($('relay').checked) { $('relay').checked=false; await make(true); }
      await call('/connect/relay/start',{config:{version,url:address.origin,secret},legacy,remember:!legacy && $('rememberRelay').checked});
      $('relayStatus').textContent='正在连接中继…'; await refresh();
    } catch { $('relayStatus').textContent='导入失败，请选择部署脚本生成的 relay-config.json 并确认电脑端组件完整。'; }
  };
  $('disconnectRelay').onclick=async()=>{
    try {
      await call('/connect/relay/stop',{});
      if ($('relay').checked) { $('relay').checked=false; await make(true); }
      $('rememberRelay').checked=false; $('legacyRelay').checked=false; await refresh();
    } catch (e) { $('relayStatus').textContent=e.message; }
  };
  $('photo').onclick = () => $('file').click();
  $('file').onchange = async () => {
    const file = $('file').files[0], ticket = current; $('file').value = '';
    if (!file) return;
    let image;
    try {
      if (file.size > 16000000) throw new Error();
      image = await createImageBitmap(file);
      if (current === ticket) await apply(read(image, image.width, image.height));
    } catch { note('无法读取图片，请改为粘贴回传码。', true); }
    finally { image?.close(); }
  };
  function stopCamera() {
    ++scanVersion; clearTimeout(scanTimer); videoStream?.getTracks().forEach(t => t.stop()); videoStream = null;
    $('video').srcObject = null; $('video').hidden = true; $('camera').textContent = '扫码';
  }
  $('camera').onclick = async () => {
    if (videoStream) return stopCamera();
    if (!current || $('apply').disabled) return;
    const version = ++scanVersion, v = $('video');
    const fail = () => { if (version === scanVersion) { stopCamera(); note('摄像头不可用，请改为粘贴回传码或识别图片。', true); } };
    try {
      const stream = await navigator.mediaDevices.getUserMedia({video: {width: { ideal: 1280 }}, audio: false});
      if (version !== scanVersion) { stream.getTracks().forEach(t => t.stop()); return; }
      videoStream = v.srcObject = stream; v.hidden = false; $('camera').textContent = '停止扫码'; await v.play();
      function tick() {
        if (version !== scanVersion) return;
        try {
          const code = read(v, v.videoWidth, v.videoHeight);
          if (code) { stopCamera(); apply(code); } else scanTimer = setTimeout(tick, 260);
        } catch { fail(); }
      }
      tick();
    } catch { fail(); }
  };
  window.addEventListener('pagehide', stopCamera);
  document.addEventListener('visibilitychange', () => { if (document.hidden) stopCamera(); });
  refresh(); setInterval(refresh, 3000); setInterval(clock, 1000);
})();

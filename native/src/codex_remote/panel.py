"""Native pairing, device and service management; bridge IPC never opens a browser."""
import io
import json
import os
from pathlib import Path
import shutil
import sys
import qrcode
import time
from PySide6.QtCore import QProcess, QProcessEnvironment, QTimer, Qt, QObject
from PySide6.QtGui import QPixmap, QFontDatabase
from PySide6.QtWidgets import (QApplication,QLineEdit,QComboBox,QSpinBox,QCheckBox,QPlainTextEdit,
    QFileDialog,QDialog,QSizePolicy)
from codex_desktop.design import (confirm, Editor,Banner,Page,button,label,symbol,row,col,field,frame,heading,
    table,fill,separator,named)
from codex_desktop.storage import Lease


def runtime_root():
    bundled = Path(getattr(sys, '_MEIPASS', Path(__file__).parents[3])) / 'remote-runtime'
    return bundled if bundled.exists() else Path(__file__).parents[3]


def default_data():
    legacy = Path(os.environ.get('LOCALAPPDATA', Path.home() / '.local/share')) / 'CodexRemote' / 'bridge'
    return Path(os.environ.get('CODEX_MOBILE_DATA') or legacy)


class RemotePanel(QObject):
    def __init__(self,shell,store):
        super().__init__(shell)
        self.shell,self.store,self.mock=shell,store,shell.mock
        self.message=shell.message
        self.process=self.lease=self.ticket=None
        self.running=False
        self.pending,self.sequence,self.buffer={},0,b''
        self.snapshot={}
        self.settings=store.get("remote_settings",{})
        bundled=Path(getattr(sys,"_MEIPASS",""))/"node"/("node.exe" if os.name=="nt" else "node")
        self.node=QLineEdit(self.settings.get("node",str(bundled) if bundled.is_file() else shutil.which("node") or ""))
        cli=shutil.which("codex.exe" if os.name=="nt" else "codex")
        if not cli and os.name=="nt":
            cli=Path(os.environ.get("LOCALAPPDATA",""))/"Programs/OpenAI/Codex/bin/codex.exe"
        self.codex=QLineEdit(self.settings.get("codex",str(cli or "")))
        self.data=QLineEdit(str(store.root/"mock/remote/data") if self.mock else self.settings.get("data",str(default_data())))
        self.port=QSpinBox()
        self.port.setRange(1024,65535)
        self.port.setValue(self.settings.get("port",8787))
        self.start_button=button("启动远程","play","primary",self.start_service)
        self.stop_button=button("停止远程","stop","normal",self.stop_service)
        self.state=label("未启动","offline")
        self.detail=label("启动后可生成一次性配对码","quiet")
        self.qr=label("启动远程服务后生成二维码","qr",True)
        self.qr.setAlignment(Qt.AlignCenter)
        self.qr.setFixedSize(268,268)
        self.expiry=label("尚未生成","small")
        self.ip=QComboBox()
        self.ip.setPlaceholderText("选择网卡")
        self.use_p2p=QCheckBox("WebRTC 直连")
        self.use_relay=QCheckBox("加密中继")
        self.answer=QLineEdit()
        self.answer.setPlaceholderText("粘贴手机回传码")
        self.submit=button("提交","check","link",self.submit_answer)
        self.use_p2p.toggled.connect(self.toggle_answer)
        self.toggle_answer(False)
        self.copy=button("复制连接码","copy","normal",self.copy_code)
        self.create=button("生成配对码","qr","primary",self.create_code)
        self.devices=table(["设备 ID","配对时间"])
        self.devices.setMinimumHeight(95)
        self.devices.setMaximumHeight(154)
        self.device_count=label("0","count")
        self.revoke_btn=button("撤销","trash","danger",self.revoke)
        self.empty=frame(row(None,symbol("phone","#9099b3",28),None),
            row(None,label("暂无配对设备","field"),None),
            row(None,label("配对成功后，设备会显示在这里。","small"),None),
            style="well",margin=(8,20,8,20),gap=7)
        self.approvals=QComboBox()
        self.approvals.setSizeAdjustPolicy(QComboBox.AdjustToMinimumContentsLengthWithIcon)
        self.approval_count=label("0","count")
        self.approvals.currentIndexChanged.connect(self.show_approval)
        self.command=QPlainTextEdit()
        self.command.setReadOnly(True)
        self.command.setFont(QFontDatabase.systemFont(QFontDatabase.FixedFont))
        self.command.setStyleSheet("QPlainTextEdit{background:transparent; border:none; padding:0; min-height:24px; font-size:14px;}")
        self.command.setAccessibleName("待确认的操作内容")
        self.approval_title=label("等待确认","subtitle")
        self.approval_session=label("","small")
        self.approval_session.setSizePolicy(QSizePolicy.Ignored,QSizePolicy.Fixed)
        self.approval_expiry=label("","amber")
        self.approval_type=label("","accent")
        self.scope=label("只授权本次操作","quiet")
        self.details=button("查看详情","eye","link",self.inspect_approval)
        self.preview=frame(row(self.approval_type,None,self.details),self.command,style="well",margin=(14,6,12,10),gap=3)
        self.action_pending=None
        self.action_id=None
        self.guard=QTimer(self)
        self.guard.setSingleShot(True)
        self.guard.timeout.connect(self.enable_actions)
        self.no_approval=label("没有等待确认的操作。新请求会同步到已连接的手机。","muted",True)
        self.approve_btn=button("允许一次","check","primary",lambda:self.approve(True))
        self.deny_btn=button("拒绝","close","normal",lambda:self.approve(False))
        self.approve_btn.setAutoDefault(False)
        self.actions=frame(row(self.scope,None,self.deny_btn,self.approve_btn,gap=8),style="plain",margin=0)
        self.simulate=button("模拟审批","lab","link",lambda:self.call("simulate",callback=self.show_status))
        self.simulate.setVisible(self.mock)
        self.pair_mock=button("模拟配对","phone","link",self.fake_pair)
        self.pair_mock.setVisible(self.mock)
        self.relay_status=label("未连接","offline")
        self.relay_load=button("导入中继配置","link","normal",self.load_relay)
        self.relay_stop=button("断开并忘记","close","danger",lambda:self.call("relayStop"))
        self.pair_card=frame(row(symbol("qr"),label("扫码配对","subtitle"),None,self.expiry),
            row(None,self.qr,None),
            label("模拟连接仅在本机有效，手机无法扫描连接。" if self.mock else "用手机打开 Codex 远程，扫描上方二维码。请勿分享配对码。","muted",True),
            row(self.ip,self.use_p2p,self.use_relay),row((self.answer,1),self.submit),
            row((self.copy,1),(self.create,1)),gap=12)
        self.approval_card=frame(
            row(frame(symbol("shield",size=22),style="soft",margin=10),
                col(self.approval_title,self.approval_session,gap=2),
                self.approval_count,self.approval_expiry,self.simulate,gap=9),
            self.no_approval,self.approvals,self.preview,self.actions,gap=13)
        self.approval_card.layout().itemAt(0).layout().setStretch(1,1)
        self.devices.setMaximumHeight(112)
        right=col(self.approval_card,
                  frame(row(symbol("phone"),label("已配对设备","subtitle"),self.device_count,None,
                        self.pair_mock,self.revoke_btn,gap=6),self.empty,self.devices,margin=(20,12,18,14)),
                  frame(row(symbol("cloud"),label("端到端加密中继","subtitle"),self.relay_status,None,
                        button("设置","next","link",lambda:shell.switch("connection"))),margin=(18,10,14,10)),gap=14)
        columns=row((self.pair_card,11),right,gap=16)
        columns.setStretch(1,12)
        self.page=Page(heading("远程连接","管理手机配对、已连接设备和 Codex 审批。",button("连接设置","settings","normal",lambda:shell.switch("connection"))),
            Banner(frame(symbol("monitor",size=24),style="card",margin=11),
            col(row(label("远程服务","heading"),self.state,None),self.detail,gap=5),None,
            self.start_button,self.stop_button,remote=True),columns)
        self.page.responsive=[(columns,900)]
        shell.add_page("remote","远程连接","phone",self.page)
        self.save=button("保存设置","check","primary",self.save_settings)
        self.options=Page(heading("连接设置","服务停止后可更改路径和端口。"),
           frame(row(symbol("monitor"),label("运行环境","subtitle"),None),
              field("Codex CLI",self.codex),field("Node.js",self.node),
              field("配对与会话目录",self.data),field("监听端口",self.port),
              label("真实模式由官方 app-server 生成请求头。仅在可信专用网络开放局域网端口。","muted",True)),
           frame(row(symbol("shield"),label("端到端加密中继","subtitle"),None),
              label("导入自建 HTTPS 中继配置后，可在配对时勾选加密中继。中继只转发密文和必要的路由信息。","muted",True),
              row(self.relay_load,self.relay_stop,None)),
           row(button("返回配对","back","quiet",lambda:shell.switch("remote")),None,self.save))
        shell.add_page("connection","连接设置","settings",self.options)
        self.timer=QTimer(self)
        self.timer.timeout.connect(self.poll)
        self.timer.start(1000)
        self.show_status({})

    def save_settings(self):
        if self.mock or self.process:return
        self.store.set("remote_settings",dict(node=self.node.text(),codex=self.codex.text(),data=self.data.text(),port=self.port.value()))
        self.message.setText("已保存连接设置。")

    def copy_code(self):
        if self.ticket:
            QApplication.clipboard().setText(self.ticket["code"])
            self.message.setText("已复制一次性连接码。请勿转发给他人。")

    def toggle_answer(self,enabled):
        self.answer.setVisible(enabled)
        self.submit.setVisible(enabled)

    def submit_answer(self):
        if self.ticket:
            self.call("answer",dict(code=self.answer.text().strip(),sessionId=self.ticket["sessionId"]),
                      lambda _:self.answer.clear())

    def fake_pair(self):
        if self.ticket and self.mock:
            self.call("mockPair",dict(code=self.ticket["code"]),self.show_status)

    def start_service(self):
        if self.process:
            return
        try:
            node = self.node.text().strip()
            if not self.data.text().strip() or not Path(self.data.text().strip()).is_absolute():
                raise RuntimeError("请选择独立的配对数据目录。")
            self.lease = Lease(self.store.root if self.mock else Path(self.data.text().strip()), 'native-remote')
            bundled = Path(getattr(sys, '_MEIPASS', '')) / 'node' / ('node.exe' if os.name == 'nt' else 'node')
            if not node and bundled.is_file():
                node = str(bundled)
            if not node or not Path(node).is_file():
                raise RuntimeError('未找到 Node.js，请安装 Node.js 24 或指定路径。')
            if not self.mock and (not self.codex.text().strip() or not Path(self.codex.text().strip()).is_file()):
                raise RuntimeError('未找到官方 Codex CLI，请先安装或指定路径。')
            self.process = QProcess(self)
            env = QProcessEnvironment.systemEnvironment()
            env.insert('CODEX_MOBILE_DATA', self.data.text().strip())
            env.insert('CODEX_MOBILE_BIN', self.codex.text().strip())
            self.process.setProcessEnvironment(env)
            self.process.setWorkingDirectory(str(runtime_root()))
            self.process.readyReadStandardOutput.connect(self.receive)
            self.process.readyReadStandardError.connect(lambda: self.process and self.process.readAllStandardError())
            self.process.finished.connect(self.finished)
            self.process.errorOccurred.connect(lambda _: self.message.setText('远程进程启动或通信失败，请检查 Node.js 与运行文件。'))
            self.process.start(node, [str(runtime_root() / 'desktop/native-host.js')])
            if not self.process.waitForStarted(3000):
                raise RuntimeError('无法启动远程服务进程')
            self.show_status({})
            self.call('start', dict(mode="mock" if self.mock else "real",port=self.port.value(),mockRoot=str(self.store.root / 'mock' / 'remote')),self.started)
        except Exception as exc:
            self.message.setText(str(exc))
            self.stop_service()

    def started(self, result):
        self.running = True
        self.show_status(result)
        if self.ip.currentData():self.create_code()

    def call(self, method, params=None, callback=None):
        if not self.process or self.process.state() != QProcess.Running:
            self.message.setText('请先启动远程服务')
            return
        self.sequence += 1
        self.pending[self.sequence] = (method,callback)
        self.process.write((json.dumps(dict(id=self.sequence, method=method, params=params or {}))+'\n').encode())

    def receive(self):
        self.buffer += bytes(self.process.readAllStandardOutput())
        while b'\n' in self.buffer:
            raw, self.buffer = self.buffer.split(b'\n', 1)
            try:
                value = json.loads(raw)
                if 'id' not in value:
                    continue
                method,callback = self.pending.pop(value['id'], ('',None))
                if method=="approval":self.action_pending=None
                if 'error' in value:
                    self.message.setText(value['error'])
                    if method=="start": QTimer.singleShot(0,self.stop_service)
                elif callback:
                    callback(value.get('result', {}))
            except (ValueError, TypeError):
                self.message.setText('本机服务返回无效响应')

    def show_status(self,value):
        self.snapshot=value
        up=self.running and bool(value.get("ready"))
        active=self.process is not None
        self.shell.status("remote",up,"初始化中" if active and not up else None)
        self.start_button.setVisible(not active)
        self.stop_button.setVisible(active)
        for w in (self.codex,self.node,self.data,self.port,self.save):w.setEnabled(not active and not self.mock)
        self.state.setText("●  已就绪" if up else "启动中" if active else "未启动")
        self.state.setObjectName("online" if up else "offline")
        self.state.style().unpolish(self.state)
        self.state.style().polish(self.state)
        if up:
            self.detail.setText(("离线模拟" if self.mock else "官方 app-server")+
                "   ·   端口 "+str(value["httpPort"])+"   ·   "+str(value.get("online",0))+" 台在线")
        else:self.detail.setText("正在连接 Codex…" if active else "启动后可生成一次性配对码")
        addresses=[i["address"] for i in value.get("ips",[])]
        if addresses!=[self.ip.itemData(i) for i in range(self.ip.count())]:
            current=self.ip.currentData()
            self.ip.clear()
            for ip in addresses:self.ip.addItem(ip,ip)
            if addresses:self.ip.setCurrentIndex(addresses.index(current) if current in addresses else 0)
        devices=value.get("devices",[])
        self.device_count.setText(str(len(devices)))
        self.empty.setVisible(not devices)
        self.devices.setVisible(bool(devices))
        self.revoke_btn.setVisible(bool(devices))
        fill(self.devices,[(d["id"],time.strftime("%m-%d  %H:%M",time.localtime(d["createdAt"]/1000))) for d in devices])
        if devices and self.devices.currentRow()<0:self.devices.selectRow(0)
        entries=value.get('approvals',[])
        self.approval_count.setText(str(len(entries)))
        self.approval_count.setVisible(len(entries)>1)
        self.no_approval.setVisible(not entries)
        self.approvals.setVisible(len(entries)>1)
        self.simulate.setVisible(self.mock and not entries)
        for w in (self.approval_session,self.approval_expiry,self.preview,self.actions):w.setVisible(bool(entries))
        ids=[a["id"] for a in entries]
        if ids!=[self.approvals.itemData(i) for i in range(self.approvals.count())]:
            prev=self.approvals.currentData()
            self.approvals.blockSignals(True)
            self.approvals.clear()
            for a in entries:
                self.approvals.addItem(a["title"]+"   ·   "+str(a.get("threadId") or "当前会话")[:32],a["id"])
            if prev in ids:self.approvals.setCurrentIndex(ids.index(prev))
            self.approvals.blockSignals(False)
            self.show_approval()
        if entries:
            self.enable_actions()
        relay=value.get("relay",{}).get("state","off")
        self.relay_status.setText({"off":"未连接","online":"已加密","invalid":"配置无效","connecting":"连接中","retry":"重连中"}.get(relay,"正在重连"))
        self.relay_load.setEnabled(up and not self.mock)
        self.relay_stop.setEnabled(up and relay!="off" and not self.mock)
        self.create.setEnabled(up)
        self.simulate.setEnabled(up)
        self.ip.setEnabled(up)
        self.use_p2p.setEnabled(up and not self.mock)
        self.use_relay.setEnabled(up and relay=="online")
        if relay!="online":self.use_relay.setChecked(False)
        if self.ticket:
            seconds=max(0,int(self.ticket["expiresAt"]/1000-time.time()))
            self.expiry.setText(f"一次有效  ·  {seconds//60:02d}:{seconds%60:02d}")
            used=self.ticket["sessionId"] not in value.get("tickets",[self.ticket["sessionId"]])
            if not seconds or used or not up:
                self.ticket=None
                self.qr.setText("配对码已使用或失效")
                self.expiry.setText("请重新生成")
        self.copy.setEnabled(bool(self.ticket))
        self.pair_mock.setEnabled(bool(self.ticket))
        self.create.setText("重新生成" if self.ticket else "生成配对码")

    def show_approval(self):
        entry=next((a for a in self.snapshot.get("approvals",[]) if a["id"]==self.approvals.currentData()),None)
        self.action_id=entry["id"] if entry else None
        self.approval_title.setText("允许"+entry["title"]+"吗？" if entry else "等待确认")
        self.command.setPlainText(entry["detail"] if entry else "")
        if not entry:return
        session="离线演示" if self.mock else entry.get("threadId") or "当前会话"
        self.approval_session.setText("会话  ·  "+self.approval_session.fontMetrics().elidedText(session,Qt.ElideMiddle,185))
        self.approval_session.setToolTip(session)
        scope=entry.get("scope","once")
        self.approval_type.setText({"turn":"申请的权限","session":"目录授权"}.get(scope,"文件操作" if entry["title"]=="修改文件" else "即将执行"))
        self.approve_btn.setText({"turn":"允许本轮","session":"允许本会话"}.get(scope,"允许一次"))
        self.command.setFixedHeight(32 if len(entry["detail"])<36 and "\n" not in entry["detail"] else 88)
        self.scope.setText("仅模拟，不会执行" if self.mock else {"turn":"仅当前轮次","session":"本会话可写入"}.get(scope,"只授权本次操作"))
        # A remote decision can remove an item under the pointer between press and release.
        self.guard.start(450)
        self.enable_actions()

    def enable_actions(self):
        entry=next((a for a in self.snapshot.get("approvals",[]) if a["id"]==self.action_id),None)
        if not entry:return
        seconds=max(0,int(entry["expiresAt"]/1000-time.time()+.999))
        self.approval_expiry.setText(f"{seconds//60:02d}:{seconds%60:02d} 后失效" if seconds else "已过期")
        for b in (self.approve_btn,self.deny_btn):
            b.setEnabled(seconds>0 and not self.guard.isActive() and self.action_pending!=self.action_id)

    def inspect_approval(self):
        entry=next((a for a in self.snapshot.get("approvals",[]) if a["id"]==self.action_id),None)
        if not entry:return
        view=QDialog(self.shell)
        view.setWindowTitle("操作详情")
        view.resize(650,460)
        full=QPlainTextEdit()
        full.setReadOnly(True)
        full.setPlainText(entry["detail"])
        parts=[row(symbol("shield"),label(entry["title"],"heading"),None),
               label("会话  ·  "+(entry.get("threadId") or "当前会话"),"quiet",True),(full,1)]
        for key,name in (("cwd","工作目录"),("reason","申请原因")):
            if entry.get(key) and entry[key]!=entry["detail"]:
                parts.append(label(name+"  ·  "+entry[key],"muted",True))
        parts.append(row(label("请返回待确认列表处理该请求。","small"),None,button("返回",callback=view.accept)))
        view.setLayout(col(*parts,margin=24,gap=14))
        view.exec()
        view.deleteLater()

    def create_code(self):
        if self.ticket:
            self.call('cancel', {'sessionId': self.ticket['sessionId']})
        self.call('create', {'ip': self.ip.currentData(), 'p2p': self.use_p2p.isChecked(), 'relay': self.use_relay.isChecked()}, self.show_code)

    def show_code(self, value):
        self.ticket = value
        matrix=qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_L,border=4,box_size=4)
        matrix.add_data(value['code'])
        matrix.make(fit=True)
        size=matrix.modules_count+8
        scale=max(1,264//size)
        matrix.box_size=scale
        image=matrix.make_image(fill_color="#151934",back_color="white")
        raw=io.BytesIO()
        image.save(raw,format="PNG")
        pixmap=QPixmap()
        pixmap.loadFromData(raw.getvalue())
        self.qr.setPixmap(pixmap)
        self.snapshot["tickets"]=[value["sessionId"]]
        self.show_status(self.snapshot)

    def revoke(self):
        index=self.devices.currentRow()
        rows=self.snapshot.get("devices",[])
        if 0<=index<len(rows):
            did=rows[index]["id"]
            if confirm(self.shell,"撤销配对","断开并撤销设备 "+did+" 的访问权限？"):
                self.call("revoke",{"id":did},lambda _:self.poll())

    def approve(self,allow):
        ident=self.approvals.currentData()
        if ident and self.action_id==ident and self.approve_btn.isEnabled():
            self.action_pending=ident
            self.enable_actions()
            self.call("approval",{"id":ident,"allow":allow},lambda _:self.poll())

    def load_relay(self):
        filename, _ = QFileDialog.getOpenFileName(self.shell, '导入自建中继配置', '', 'JSON (*.json)')
        if not filename:
            return
        try:
            value = json.loads(Path(filename).read_text(encoding = 'utf-8-sig'))
            self.call('relayStart', {'config': value, 'remember': True, 'legacy': False})
        except (OSError, ValueError):
            self.message.setText('中继配置文件无效')

    def poll(self):
        if self.running and not self.pending:
            self.call('status', callback=self.show_status)

    def finished(self):
        self.running = False
        self.state.setText('远程已停止')
        self.pending.clear()
        self.action_pending=None
        self.buffer=b''
        self.ticket=None
        self.qr.setText("启动远程服务后生成二维码")
        self.expiry.setText("尚未生成")
        self.process = None
        self.show_status({})
        if self.lease:
            self.lease.close()
            self.lease = None

    def stop_service(self):
        if self.process:
            process=self.process
            process.closeWriteChannel()
            if not process.waitForFinished(5000):
                process.kill()
                process.waitForFinished(3000)
            if self.process is not None:self.finished()
        if self.lease:
            self.lease.close()
            self.lease = None
        self.running = False
        self.show_status({})

    def close(self):
        self.timer.stop()
        self.stop_service()

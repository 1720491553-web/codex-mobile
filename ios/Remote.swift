import SwiftUI
import VisionKit
import Vision
import AVFoundation

let disclaimer = "作者没有 iOS 设备，iOS 版本未经真机验证，不保证可以正常使用。"
private let accent = Color(red:0.34, green:0.29, blue:0.87)
private extension Dictionary where Key==String,Value==Any {
    func str(_ k:String) -> String {self[k] as? String ?? ""}
    func rows(_ k:String) -> [JSON] {self[k] as? [JSON] ?? []}
}

@main struct RemoteApp: App {
    var body: some Scene { WindowGroup { RemoteView().tint(accent) } }
}
struct Scanner: UIViewControllerRepresentable {
    var scanned:(String)->Void
    final class Coordinator:NSObject,DataScannerViewControllerDelegate {
        var scanned:(String)->Void
        init(_ action:@escaping(String)->Void){scanned=action}
        func dataScanner(_ dataScanner:DataScannerViewController,didAdd addedItems:[RecognizedItem],allItems:[RecognizedItem]){
            for item in addedItems {
                if case .barcode(let code)=item,let text=code.payloadStringValue,text.hasPrefix("CR2.") {
                    dataScanner.stopScanning()
                    scanned(text)
                    return
                }
            }
        }
    }
    func makeCoordinator()->Coordinator { Coordinator(scanned) }
    func makeUIViewController(context:Context)->DataScannerViewController{
        let scanner=DataScannerViewController(recognizedDataTypes:[.barcode(symbologies:[.qr])],isHighlightingEnabled:true)
        scanner.delegate=context.coordinator
        return scanner
    }
    func updateUIViewController(_ scanner:DataScannerViewController,context:Context){
        if !scanner.isScanning { try? scanner.startScanning() }
    }
}
struct RemoteView: View {
    @AppStorage("seenNotice") private var seen=false
    @State private var code = ""
    @State private var draft = ""
    @State private var status = ""
    @State private var problem = ""
    @State private var model = ""
    @State private var effort = ""
    @State private var target = ""
    @State private var demo = false
    @State private var relay = false
    @State private var sending = false
    @State private var page:Page?
    @State private var device:Device?
    @State private var state: JSON = [:]
    @State private var thread: JSON = [:]
    @State private var revision=0
    @State private var reviewing=""
    @Environment(\.scenePhase) private var phase
    enum Page:String,Identifiable {case scan,settings,approval,about;var id:String{rawValue}}
    private var connected:Bool { demo || device != nil }
    private var pending:JSON? { state.rows("approvals").first }
    private var current:String {state.str("currentThreadId")}
    private var active:Bool {thread["busy"] as? Bool == true}
    private var levels:[String]{state.rows("models").first{$0.str("id")==model}?["efforts"] as? [String] ?? []}
    private var notice:some View {
        Label(disclaimer,systemImage:"exclamationmark.triangle.fill").font(.callout.bold())
            .foregroundStyle(.orange).padding().background(.orange.opacity(0.09),in:RoundedRectangle(cornerRadius:16))
    }
    var body:some View {
        NavigationStack {
            VStack(spacing:12){
                if !problem.isEmpty { Text(problem).font(.footnote).foregroundStyle(.red).padding(.horizontal) }
                if connected { chat } else { welcome }
            }
            .navigationTitle(connected ? (demo ? "离线模拟":"Codex 远程"):"")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if connected {
                    ToolbarItem(placement:.topBarLeading){
                        Menu {
                            Button("新对话"){perform("/api/new",["threadId":current])}
                            ForEach(state.rows("threads").indices,id:\.self){i in
                                let row=state.rows("threads")[i]
                                Button(row.str("title")){perform("/api/switch",["threadId":row.str("id")])}
                            }
                            Button("断开连接",role:.destructive){
                                revision+=1;device=nil;demo=false;state=[:];thread=[:];draft="";problem="";status=""
                            }
                        } label:{Image(systemName:"sidebar.left")}
                    }
                }
                ToolbarItem(placement:.topBarTrailing){Button("关于"){page = .about}}
            }
            .sheet(item:$page){sheet in
                switch sheet {
                case .scan: Scanner {value in code=value;page=nil}
                case .settings: settings
                case .approval: approval
                case .about:
                    ScrollView{VStack(alignment:.leading,spacing:18){
                        Text("关于 Codex 远程").font(.title.bold())
                        notice
                        ForEach(["LICENSE","v1.8.0-MIT.txt"],id:\.self){file in
                            if let url=Bundle.main.url(forResource:file,withExtension:nil),let text=try? String(contentsOf:url,encoding:.utf8){
                                Text(verbatim:text).font(.caption).textSelection(.enabled)
                            }
                        }
                    }.padding(24)}
                }
            }
            .task(id:connected && phase == .active){
                while connected && !demo && phase == .active && !Task.isCancelled {
                    if !sending { await refresh() }
                    try? await Task.sleep(for:.seconds(active ? 1:3))
                }
            }
        }
    }
    private var welcome:some View {
        ScrollView{
            VStack(spacing:20){
                Image("codex-cloud").resizable().scaledToFit().frame(width:92,height:92).padding(.top,32)
                Text("Codex 远程").font(.largeTitle.bold())
                Text("在手机上继续电脑里的对话").foregroundStyle(.secondary)
                notice
                if !seen {Button("我已了解"){seen=true}.buttonStyle(.borderedProminent)}
                else {
                    if let saved=Device.load(){ Button("连接已配对的电脑"){device=saved} }
                    SecureField("粘贴一次性连接码",text:$code).textFieldStyle(.roundedBorder)
                    Button("扫描二维码",systemImage:"qrcode.viewfinder"){
                        Task {
                            guard await AVCaptureDevice.requestAccess(for:.video),DataScannerViewController.isSupported,DataScannerViewController.isAvailable else {
                                problem="相机不可用，请粘贴配对码";return
                            }
                            page = .scan
                        }
                    }
                    Toggle("使用端到端加密中继",isOn:$relay)
                    if !relay {Text("局域网直连使用 HTTP，仅在可信网络中使用。").font(.footnote)}
                    Button("配对并连接"){
                        sending=true;problem=""
                        Task {
                            defer {sending=false}
                            do{
                                let d=try await Device.pair(code.trimmingCharacters(in:.whitespacesAndNewlines),relay:relay)
                                try d.save();device=d;code=""
                            }catch{problem=error.localizedDescription}
                        }
                    }.buttonStyle(.borderedProminent).disabled(code.isEmpty || sending)
                    Button("体验离线模拟"){practice()}.disabled(sending)
                }
            }.padding(24)
        }.background(LinearGradient(colors:[accent.opacity(0.12),.clear],startPoint:.top,endPoint:.bottom))
    }
    private var chat:some View {
        VStack(spacing:10){
            Button {
                target=current;model=state.str("model");effort=state.str("effort");page = .settings
            }label:{
                let title=state.rows("models").first{$0.str("id")==state.str("model")}?.str("displayName") ?? state.str("model")
                Text(title+" · "+state.str("effort")).font(.subheadline.bold())
                Image(systemName:"chevron.down")
            }.disabled(state.rows("models").isEmpty)
            if pending != nil {Button("等待确认 · 查看操作",systemImage:"checkmark.shield"){reviewing=pending?.str("id") ?? "";page = .approval}}
            ScrollView {
                LazyVStack(alignment:.leading,spacing:14){
                    ForEach(thread.rows("items").indices,id:\.self){i in
                        let item=thread.rows("items")[i]
                        let user=item.str("kind")=="user"
                        let text=item.str("text").isEmpty ? item.str("command"):item.str("text")
                        if !text.isEmpty {
                            Text(verbatim:text).textSelection(.enabled).padding(12)
                                .background(user ? accent.opacity(0.12):Color.secondary.opacity(0.06),in:RoundedRectangle(cornerRadius:16))
                                .frame(maxWidth:.infinity,alignment:user ? .trailing:.leading)
                        }
                    }
                }.padding()
            }.defaultScrollAnchor(.bottom)
            HStack {
                Text(status).font(.footnote).foregroundStyle(.secondary)
                if active {Button("停止"){perform("/api/stop",["threadId":current])}}
            }
            HStack {
                TextField("发送消息",text:$draft,axis:.vertical).lineLimit(1...5)
                Button("发送",systemImage:"arrow.up.circle.fill"){
                    perform("/api/send",["text":draft,"threadId":current,"requestId":UUID().uuidString])
                }.labelStyle(.iconOnly).font(.title2).disabled(sending || active || draft.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty)
            }.padding().background(.thinMaterial,in:RoundedRectangle(cornerRadius:22)).padding(.horizontal)
        }.animation(.easeInOut(duration:0.2),value:pending != nil)
    }
    private var settings:some View {
        NavigationStack{
            Form{
                Section("模型与渠道"){
                    ForEach(state.rows("models").indices,id:\.self){i in
                        let row=state.rows("models")[i]
                        Button{withAnimation{model=row.str("id");if !levels.contains(effort){effort=""}}}label:{
                            HStack{Text(row.str("displayName"));Spacer();if model==row.str("id"){Image(systemName:"checkmark")}}
                        }
                    }
                }
                Section("思考强度"){
                    ForEach(levels,id:\.self){level in
                        Button{effort=level}label:{HStack{Text(level);Spacer();if effort==level{Image(systemName:"checkmark")}}}
                    }
                }
            }.navigationTitle("选择模型").toolbar{
                Button("完成"){page=nil;perform("/api/settings",["model":model,"effort":effort,"threadId":target])}
                    .disabled(!levels.contains(effort) || target != current || sending)
            }
        }
    }
    @ViewBuilder private var approval:some View {
        if let req=pending,req.str("id")==reviewing {
            let scope=req.str("scope")
            let allow=scope=="turn" ? "允许本轮":(scope=="session" ? "允许本会话":"允许一次")
            let hint=scope=="turn" ? "授权仅在当前轮次有效。":(scope=="session" ? "在本次会话中允许写入此目录。":"授权仅对本次操作有效。")
            VStack(alignment:.leading,spacing:18){
                HStack{
                    Image(systemName:"checkmark.shield").font(.title).foregroundStyle(accent)
                    Text("允许"+req.str("title")+"吗？").font(.title3.bold())
                    Spacer(); Button("稍后"){page=nil}
                }
                Text("会话 · "+req.str("threadId")).font(.footnote).foregroundStyle(.secondary)
                ScrollView{ Text(verbatim:[req.str("detail"),req.str("cwd"),req.str("reason")].filter{!$0.isEmpty}.joined(separator:"\n")).font(.body.monospaced()).textSelection(.enabled).frame(maxWidth:.infinity,alignment:.leading).padding() }
                    .background(.thinMaterial,in:RoundedRectangle(cornerRadius:16))
                Text(hint).font(.footnote).foregroundStyle(.secondary)
                HStack{
                    Button {decide(req,false)} label:{Text("拒绝").frame(maxWidth:.infinity)}.buttonStyle(.bordered)
                    Button {decide(req,true)} label:{Text(allow).frame(maxWidth:.infinity)}.buttonStyle(.borderedProminent)
                }.controlSize(.large).disabled(sending)
            }.padding(24).presentationDetents([.medium,.large])
        }
    }
    private func decide(_ req:JSON,_ allow:Bool){
        page=nil;perform("/api/approval",["id":req.str("id"),"allow":allow])
    }
    private func practice(){
        demo=true;problem="";status="离线模拟 · 仅在本机演示"
        state=["currentThreadId":"demo","model":"astra","effort":"high","models":[["id":"astra","displayName":"GPT 6.3 Astra · 模拟渠道","efforts":["low","medium","high","xhigh","max","ultra","persistent"]]]]
        thread=["items":[["kind":"assistant","text":"发送一条消息，体验任务审批。"]]]
    }
    private func perform(_ route:String,_ args:JSON){
        guard !sending else{return}
        if demo {
            switch route {
            case "/api/settings":state.merge(args){_,v in v}
            case "/api/send":
                thread["items"]=thread.rows("items")+[["kind":"user","text":draft]]
                draft="";reviewing="sample";state["approvals"]=[["title":"修改文件","threadId":"离线模拟","id":"sample","detail":"创建 example.txt（仅模拟）"]];page = .approval
            case "/api/approval":
                state["approvals"]=[JSON]()
                thread["items"]=thread.rows("items")+[["kind":"assistant","text":args["allow"] as? Bool == true ? "演示已完成":"操作已拒绝"]]
            default:practice()
            }
            return
        }
        guard let link=device else{return}
        revision+=1;let ticket=revision
        sending=true
        Task{
            defer{sending=false}
            do{
                _=try await link.call(route,args)
                guard ticket==revision else{return}
                if route=="/api/send" && args.str("text")==draft {draft=""}
                await refresh()
            }catch{problem="操作未确认，请核对电脑上的任务状态。"}
        }
    }
    private func refresh() async {
        guard let link=device else{return}
        let ticket=revision
        do{
            let data=try await link.call("/api/state")
            guard ticket==revision,!Task.isCancelled,let snapshot=data["state"] as? JSON else{return}
            let old=pending?.str("id")
            state=snapshot;thread=data["thread"] as? JSON ?? [:]
            problem="";status=active ? "正在处理":(data["ready"] as? Bool == true ? "已连接":"等待电脑就绪")
            if page == .approval && pending?.str("id") != reviewing {page=nil}
            else if let next=pending?.str("id"),old != next && page==nil {reviewing=next;page = .approval}
        }catch{if !Task.isCancelled && ticket==revision {problem="连接中断，正在重新同步…"}}
    }
}

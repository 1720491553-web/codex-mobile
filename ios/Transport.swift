import Foundation
import CryptoKit
import Security
import Compression

typealias JSON = [String: Any]
struct Issue: LocalizedError {
    let errorDescription: String?
    init(_ text: String = "连接或验证失败，请检查电脑、配对和时间。") { errorDescription = text }
}
private extension Data {
    init(_ text: String) { self.init(text.utf8) }
    var hex: String { map {String(format:"%02x",$0)}.joined() }
    static func random16() throws -> Data {
        var bytes=[UInt8](repeating:0,count:16)
        guard SecRandomCopyBytes(kSecRandomDefault,16,&bytes)==errSecSuccess else {throw Issue()}
        return Data(bytes)
    }
    func word(_ i: Int) throws -> Int {
        guard i>=0, count>=i+4 else {throw Issue()}
        return self[i..<(i+4)].reduce(0){$0*256+Int($1)}
    }
}
private func hash(_ body: Data) -> String { Data(SHA256.hash(data:body)).hex }
private func mac(_ key: Data,_ content: Data) -> Data {
    Data(HMAC<SHA256>.authenticationCode(for:content,using:SymmetricKey(data:key)))
}
private func stamp() -> Int {Int(Date().timeIntervalSince1970*1000)}
private func json(_ data: Data) throws -> JSON {
    guard let value=try JSONSerialization.jsonObject(with:data) as? JSON else {throw Issue()}
    return value
}
private final class NoRedirect: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {completionHandler(nil)}
}
struct Device: Codable {
    let origin: String, gate: String, key: String
    private static var query: JSON {
        [kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:"CodexRemote.v2",kSecAttrAccount as String:"paired"]
    }
    static func load() -> Device? {
        var q=query
        q[kSecReturnData as String]=true
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary,&item)==errSecSuccess,let data=item as? Data else {return nil}
        return try? JSONDecoder().decode(Device.self,from:data)
    }
    func save() throws {
        let value: JSON=[kSecValueData as String:try JSONEncoder().encode(self),kSecAttrAccessible as String:kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        let result=SecItemUpdate(Self.query as CFDictionary,value as CFDictionary)
        if result==errSecItemNotFound {
            guard SecItemAdd(Self.query.merging(value){_,v in v} as CFDictionary,nil)==errSecSuccess else {throw Issue("无法保存到钥匙串")}
        } else if result != errSecSuccess {throw Issue("无法更新钥匙串")}
    }
    static func pair(_ code: String, relay: Bool) async throws -> Device {
        var b64=String(code.dropFirst(4)).replacingOccurrences(of:"-",with:"+").replacingOccurrences(of:"_",with:"/")
        b64+=String(repeating:"=",count:(4-b64.count%4)%4)
        guard code.hasPrefix("CR2."),code.count<=4100,let packed=Data(base64Encoded:b64),!packed.isEmpty else {throw Issue("连接码格式无效")}
        var bytes=[UInt8](repeating:0,count:16385)
        let size=packed.withUnsafeBytes { (buffer:UnsafeRawBufferPointer) in
            compression_decode_buffer(&bytes,16385,buffer.bindMemory(to:UInt8.self).baseAddress!,packed.count,nil,COMPRESSION_ZLIB)
        }
        guard size>0,size<=16384 else {throw Issue()}
        let offer=try json(Data(bytes.prefix(size)))
        guard offer["version"] as? Int==2,offer["role"] as? String=="host",
              let id=offer["sessionId"] as? String,id.range(of:"^[a-f0-9]{32}$",options:.regularExpression) != nil,
              let token=offer["pairToken"] as? String,token.range(of:"^[a-f0-9]{64}$",options:.regularExpression) != nil,
              let end=offer["expiresAt"] as? Int,end>stamp(),end<=stamp()+780000,offer["webrtc"]==nil else {
            throw Issue("请生成有效的局域网或加密中继连接码，关闭 WebRTC 选项。")
        }
        let origin:String, gate:String
        if relay {
            guard let r=offer["relay"] as? JSON,r["e2e"] as? Int==1,let url=r["origin"] as? String,
                  let parsed=URLComponents(string:url),parsed.scheme=="https",parsed.host != nil,
                  parsed.user==nil,parsed.password==nil,parsed.query==nil,parsed.fragment==nil,parsed.path.isEmpty,
                  let g=r["gate"] as? String,g.range(of:"^[a-f0-9]{64}$",options:.regularExpression) != nil else {throw Issue("未配置加密中继")}
            origin=url
            gate=g
        } else {
            guard let l=offer["lan"] as? JSON,let ip=l["ip"] as? String,let port=l["port"] as? Int,(1...65535).contains(port) else {throw Issue("没有可用的局域网地址")}
            let octets=ip.components(separatedBy:".").compactMap{UInt8($0)}
            guard octets.count==4,octets.map({String($0)}).joined(separator:".")==ip,
                  octets[0]==10 || (octets[0]==172 && (16...31).contains(octets[1])) || (octets[0]==192 && octets[1]==168) else {throw Issue("仅支持私有局域网地址")}
            origin="http://\(ip):\(port)"
            gate=""
        }
        let nonce=try Data.random16().hex
        let claim: JSON=["version":2,"role":"phone","sessionId":id,"nonce":nonce,"proof":mac(Data(token),Data("claim:\(id):\(nonce):")).hex]
        let answer=try await Device(origin:origin,gate:gate,key:token).call("/api/connect/claim",claim,claiming:true)
        guard answer["receipt"] as? String==mac(Data(token),Data("accepted:\(id):\(nonce)")).hex else {throw Issue()}
        return Device(origin:origin,gate:gate,key:hash(Data(mac(Data(token),Data("device:\(id):\(nonce)")).hex)))
    }
    private func exchange(_ path: String,_ body: Data?,_ headers: [String:String]) async throws -> Data {
        guard let url=URL(string:origin+path) else {throw Issue()}
        var req=URLRequest(url:url,cachePolicy:.reloadIgnoringLocalCacheData,timeoutInterval:40)
        req.httpMethod=body==nil ? "GET":"POST"
        req.httpBody=body
        req.allHTTPHeaderFields=headers
        let session=URLSession(configuration:.ephemeral,delegate:NoRedirect(),delegateQueue:nil)
        defer {session.finishTasksAndInvalidate()}
        let (bytes,response)=try await session.data(for:req)
        guard let http=response as? HTTPURLResponse,http.statusCode==200,bytes.count<=33554432 else {throw Issue()}
        return bytes
    }
    func call(_ path: String,_ payload: JSON?=nil,claiming: Bool=false) async throws -> JSON {
        let body=try payload.map {try JSONSerialization.data(withJSONObject:$0)}
        let method=body==nil ? "GET":"POST"
        var headers=["accept":"*/*"]
        if body != nil {headers["content-type"]="application/json; charset=utf-8"}
        if !claiming {
            let now=String(stamp()),nonce=try Data.random16().hex,digest=hash(body ?? Data())
            let proof=mac(Data(key),Data(["request",method,path,now,nonce,digest].joined(separator:"\n"))).hex
            headers["x-codex-device"]=[String(key.prefix(16)),now,nonce,digest,proof].joined(separator:".")
        }
        if gate.isEmpty {return try json(try await exchange(path,body,headers))}
        let route="/relay/e2e/v1",type="application/octet-stream"
        var outer=["X-Codex-Relay":gate,"Accept":type]
        let session=try await exchange(route+"/session",nil,outer)
        guard session.count==36,session.prefix(4)==Data("CRE1"),key.count==64 else {throw Issue()}
        let raw=Data(stride(from:0,to:64,by:2).compactMap{UInt8(key.dropFirst($0).prefix(2),radix:16)})
        guard raw.count==32 else {throw Issue()}
        let epoch=Data(session.dropFirst(4)),id=try Data.random16(),label="codex-remote/e2e/v1/"
        let selector=mac(raw,Data(label+"select")+epoch+id)
        let prefix=Data("CRE1")+id+selector.prefix(16)
        func derive(_ direction: String)->SymmetricKey {
            HKDF<SHA256>.deriveKey(inputKeyMaterial:SymmetricKey(data:raw),salt:epoch,info:Data(label+direction)+prefix,outputByteCount:32)
        }
        func nonce(_ seq:UInt64) throws -> AES.GCM.Nonce {
            try AES.GCM.Nonce(data:Data(repeating:0,count:4)+withUnsafeBytes(of:seq.bigEndian){Data($0)})
        }
        let meta:JSON=["method":method,"path":path,"headers":headers,"length":body?.count ?? 0,"time":stamp()]
        let m=try JSONSerialization.data(withJSONObject:meta)
        let plain=withUnsafeBytes(of:UInt32(m.count).bigEndian){Data($0)}+m+(body ?? Data())
        let sealed=try AES.GCM.seal(plain,using:derive("request"),nonce:nonce(0),authenticating:prefix)
        outer["Content-Type"]=type
        let response=try await exchange(route,prefix+sealed.ciphertext+sealed.tag,outer)
        let responseKey=derive("response")
        var pos=0,seq:UInt64=0,expected = -1,out=Data()
        while pos<response.count {
            let n=try response.word(pos)
            guard (17...65532).contains(n),pos+4+n<=response.count else {throw Issue()}
            let aad=prefix+response[pos..<(pos+4)]
            pos+=4
            let box=try AES.GCM.SealedBox(nonce:nonce(seq),ciphertext:response[pos..<(pos+n-16)],tag:response[(pos+n-16)..<(pos+n)])
            let chunk=try AES.GCM.open(box,using:responseKey,authenticating:aad)
            pos+=n
            if seq==0 {
                guard chunk.first==0 else {throw Issue()}
                let result=try json(Data(chunk.dropFirst()))
                guard result["status"] as? Int==200,let length=result["length"] as? Int,length >= -1 else {throw Issue()}
                expected=length
            } else if chunk.first==1 && chunk.count>1 {out.append(contentsOf:chunk.dropFirst())}
            else if chunk==Data([2]),pos==response.count,expected == -1 || expected==out.count {return try json(out)}
            else {throw Issue()}
            seq+=1
        }
        throw Issue()
    }
}

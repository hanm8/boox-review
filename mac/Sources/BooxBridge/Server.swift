import Foundation
import Network
import CryptoKit

final class Server {
    let listener: NWListener
    let io = DispatchQueue(label:"boox.network")
    private let work = DispatchQueue(label:"boox.store")
    private let notify = DispatchQueue(label:"boox.notify")
    private let store: Store
    private let expected: SHA256.Digest
    private var active = 0
    private var uploadBusy = false

    init(host: Host, store: Store) throws {
        self.store = store
        expected = SHA256.hash(data:Data(("Bearer "+host.token).utf8))
        let tls = NWProtocolTLS.Options()
        sec_protocol_options_set_local_identity(tls.securityProtocolOptions,host.identity)
        sec_protocol_options_set_min_tls_protocol_version(tls.securityProtocolOptions,.TLSv12)
        let parameters = NWParameters(tls:tls,tcp:NWProtocolTCP.Options())
        guard let endpointPort = NWEndpoint.Port(rawValue: port) else { throw Failure("Invalid port") }
        listener = try NWListener(using:parameters,on:endpointPort)
    }
    func start(stateChanged: @escaping (String)->Void) {
        listener.stateUpdateHandler = { state in
            switch state {
            case .ready: stateChanged("Listening on port \(port)")
            case .failed(let err): stateChanged("Stopped: \(err.localizedDescription)")
            case .waiting(let err): stateChanged("Waiting: \(err.localizedDescription)")
            default: break
            }
        }
        listener.newConnectionHandler = { [self] connection in
            guard active < 16 else { connection.cancel(); return }
            active += 1
            let request = Request(connection:connection,server:self)
            request.start()
        }
        listener.start(queue:io)
    }
    func authorize(_ value:String)->Bool { SHA256.hash(data:Data(value.utf8)) == expected }
    func claimUpload()->Bool {
        if uploadBusy { return false }
        uploadBusy = true
        return true
    }
    func finished(upload:Bool) { active -= 1; if upload { uploadBusy = false } }
    func route(_ method:String,_ path:String,_ body:Data,complete:@escaping(Int,Data,String)->Void) {
        work.async { [self] in
            func reply(_ code:Int,_ value:Any) { complete(code,(try? json(value)) ?? Data(),"application/json") }
            do {
                if method=="GET", path=="/reviews" {
                    let rows = try store.query("SELECT id,name,digest FROM reviews ORDER BY rowid DESC")
                    return reply(200,rows.map{["id":$0[0],"name":$0[1],"sha256":$0[2]]})
                }
                let parts = path.components(separatedBy:"/")
                guard parts.count==4,parts[0]=="",parts[1]=="reviews",parts[2].range(of:"^[a-f0-9]{32}$",options:.regularExpression) != nil,
                      try !store.query("SELECT id FROM reviews WHERE id=?",[parts[2]]).isEmpty else { return reply(404,["error":"Unknown review"]) }
                if method=="GET",parts[3]=="original" {
                    return complete(200,try Data(contentsOf:reviewHome.appendingPathComponent(parts[2]+"/original"),options:.mappedIfSafe),"application/octet-stream")
                }
                if method=="POST",parts[3]=="reply" {
                    switch try store.save(id:parts[2],body:body) {
                    case .done(let status): return reply(200,["status":status])
                    case .notify(let id,let revision,let thread,let message):
                        // Telling Codex can take up to 40 seconds. Run it off the store queue so the inbox stays responsive.
                        return notify.async { [self] in
                            let status = store.routeToThread(thread,message)
                            work.async { [self] in
                                _ = try? store.record(id:id,revision:revision,status:status)
                                reply(200,["status":status])
                            }
                        }
                    }
                }
                reply(404,["error":"Unknown route"])
            } catch { reply(400,["error":"Review could not be processed"]) }
        }
    }
}

// The paired client uses one fixed-length HTTP/1.1 request per TLS connection.
private final class Request {
    let connection:NWConnection, server:Server
    var header = Data(), body = Data()
    var length:Int?, method="", path=""
    var upload=false, done=false
    var timeout:DispatchWorkItem?
    init(connection:NWConnection,server:Server) { self.connection=connection;self.server=server }
    func start() {
        let expiry = DispatchWorkItem { [weak self] in self?.close() }
        timeout = expiry
        server.io.asyncAfter(deadline:.now()+120,execute:expiry)
        connection.stateUpdateHandler = { [weak self] state in if case .failed = state { self?.close() } }
        connection.start(queue:server.io)
        receive()
    }
    func close() {
        guard !done else { return }
        done=true;timeout?.cancel();connection.cancel();server.finished(upload:upload)
    }
    func send(_ status:Int,_ data:Data,_ type:String="application/json") {
        guard !done else { return }
        let phrase = [200:"OK",400:"Bad Request",401:"Unauthorized",404:"Not Found",413:"Content Too Large",503:"Busy"][status] ?? "Error"
        // Send the body as its own write so a 20 MiB original is not copied into a second buffer.
        connection.send(content:Data("HTTP/1.1 \(status) \(phrase)\r\nContent-Type: \(type)\r\nContent-Length: \(data.count)\r\nConnection: close\r\n\r\n".utf8),completion:.idempotent)
        connection.send(content:data,completion:.contentProcessed{ [self] _ in close() })
    }
    func reject(_ status:Int) { send(status,Data("{\"error\":\"Request rejected\"}".utf8)) }
    func receive() {
        connection.receive(minimumIncompleteLength:1,maximumLength:64*1024) { [self] chunk,_,end,error in
            guard !done else { return }
            if error != nil { close();return }
            if let chunk {
                if length == nil {
                    header.append(chunk)
                    if let split=header.range(of:Data("\r\n\r\n".utf8)) {
                        guard split.lowerBound <= 16384,let text=String(data:header[..<split.lowerBound],encoding:.utf8) else { return reject(400) }
                        let lines=text.components(separatedBy:"\r\n")
                        let request=lines[0].split(separator:" ")
                        guard request.count==3, ["GET","POST"].contains(String(request[0])) else { return reject(400) }
                        method=String(request[0]);path=String(request[1])
                        var fields=[String:String]()
                        for line in lines.dropFirst() {
                            guard let i=line.firstIndex(of:":") else { return reject(400) }
                            let key=line[..<i].lowercased()
                            guard fields[key]==nil else { return reject(400) }
                            fields[key]=line[line.index(after:i)...].trimmingCharacters(in:.whitespaces)
                        }
                        guard server.authorize(fields["authorization"] ?? "") else { return reject(401) }
                        guard fields["transfer-encoding"]==nil,let size=Int(fields["content-length"] ?? "0"),(0...limit).contains(size) else { return reject(413) }
                        if method=="POST" {
                            guard size>0 else { return reject(400) }
                            guard server.claimUpload() else { return reject(503) }
                            upload=true
                        } else if size != 0 { return reject(400) }
                        length=size
                        body.reserveCapacity(size)
                        body.append(header[split.upperBound...]);header=Data()
                    } else if header.count>16384 { return reject(400) }
                } else { body.append(chunk) }
            }
            if let length,body.count>=length {
                guard body.count==length else { return reject(400) }
                server.route(method,path,body) { [self] code,data,type in server.io.async { self.send(code,data,type) } }
            } else if end { close() } else { receive() }
        }
    }
}

import Foundation
import Security
import Network
import CryptoKit
import Darwin

let serviceLabel = "local.boox.review"
let domain = "gui/\(getuid())"
let serviceTarget = "\(domain)/\(serviceLabel)"
let port = UInt16(env["BOOX_REVIEW_PORT"] ?? "19437") ?? 19437

func run(_ path: String, _ args: [String], check: Bool = true) throws -> Data {
    let p = Process(), pipe = Pipe()
    p.executableURL = URL(fileURLWithPath:path)
    p.arguments = args
    p.standardOutput = pipe
    p.standardError = FileHandle.nullDevice
    try p.run()
    let data = pipe.fileHandleForReading.readDataToEndOfFile()
    p.waitUntilExit()
    if check && p.terminationStatus != 0 { throw Failure("\(path) exited with status \(p.terminationStatus)") }
    return data
}

struct Host {
    let token: String
    let certificate: Data
    let identity: sec_identity_t

    init() throws {
        try directory(reviewHome)
        let lock = open(reviewHome.appendingPathComponent(".init").path,O_RDWR | O_CREAT,0o600)
        guard lock >= 0 else { throw Failure("Cannot lock identity store") }
        defer { close(lock) }
        guard flock(lock,LOCK_EX) == 0 else { throw Failure("Cannot lock identity store") }
        let pem = reviewHome.appendingPathComponent("cert.pem"), key = reviewHome.appendingPathComponent("key.pem")
        if !fm.fileExists(atPath:pem.path) {
            guard !fm.fileExists(atPath:key.path) else { throw Failure("Existing TLS certificate is missing") }
            let tmp = reviewHome.appendingPathComponent(UUID().uuidString)
            try directory(tmp)
            defer { try? fm.removeItem(at:tmp) }
            let c = tmp.appendingPathComponent("cert"), k = tmp.appendingPathComponent("key")
            _ = try run("/usr/bin/openssl",["req","-x509","-newkey","rsa:2048","-nodes","-days","3650","-subj","/CN=BOOX Review","-keyout",k.path,"-out",c.path])
            try fm.moveItem(at:k,to:key)
            try fm.moveItem(at:c,to:pem)
        }
        let tokenFile = reviewHome.appendingPathComponent("token")
        if !fm.fileExists(atPath:tokenFile.path) {
            var random = [UInt8](repeating:0,count:32)
            guard SecRandomCopyBytes(kSecRandomDefault,random.count,&random) == errSecSuccess else { throw Failure("Secure random unavailable") }
            try Data(Data(random).base64EncodedString().utf8).write(to:tokenFile,options:.atomic)
        }
        token = try String(contentsOf:tokenFile,encoding:.utf8).trimmingCharacters(in:.whitespacesAndNewlines)
        guard token.utf8.count >= 32 else { throw Failure("Invalid pairing token") }
        certificate = try run("/usr/bin/openssl",["x509","-in",pem.path,"-outform","DER"])
        let derKey = try run("/usr/bin/openssl",["rsa","-in",key.path,"-outform","DER"])
        let attrs = [kSecAttrKeyType:kSecAttrKeyTypeRSA,kSecAttrKeyClass:kSecAttrKeyClassPrivate] as CFDictionary
        guard let cert = SecCertificateCreateWithData(nil,certificate as CFData),
              let privateKey = SecKeyCreateWithData(derKey as CFData,attrs,nil),
              let pair = SecIdentityCreate(nil,cert,privateKey),
              let id = sec_identity_create(pair) else { throw Failure("Could not load the existing TLS identity into Security.framework") }
        identity = id
    }
    func pair(host: String?) throws -> URL {
        var address = host
        if address == nil {
            let route = String(decoding:try run("/sbin/route",["-n","get","default"],check:false),as:UTF8.self)
            let iface = route.split(separator:"\n").first(where:{$0.contains("interface:")})?.split(separator:" ").last.map(String.init)
            for network in [iface,"en0","en1"].compactMap({$0}) {
                let value = String(decoding:try run("/usr/sbin/ipconfig",["getifaddr",network],check:false),as:UTF8.self).trimmingCharacters(in:.whitespacesAndNewlines)
                if !value.isEmpty { address = value; break }
            }
        }
        guard let address, !address.isEmpty else { throw Failure("Specify pair --host <LAN address>") }
        let file = reviewHome.appendingPathComponent("BOOX-pair.json")
        try json(["url":"https://\(address):\(port)","pin":sha(certificate),"token":token]).write(to:file,options:.atomic)
        return file
    }
}

func startService() throws {
    let exe = URL(fileURLWithPath:CommandLine.arguments[0]).resolvingSymlinksInPath().standardizedFileURL
    let agents = fm.homeDirectoryForCurrentUser.appendingPathComponent("Library/LaunchAgents")
    try fm.createDirectory(at:agents,withIntermediateDirectories:true)
    let plist = agents.appendingPathComponent("\(serviceLabel).plist")
    let paths = (env["PATH"] ?? "").split(separator:":").map(String.init)+["/opt/homebrew/bin","/usr/local/bin"]
    // Codex is optional: returns for Claude Code sessions are collected by its hook instead.
    var environment = ["PATH":paths.joined(separator:":")]
    environment["BOOX_CODEX"] = paths.map({URL(fileURLWithPath:$0).appendingPathComponent("codex").path}).first(where:fm.isExecutableFile(atPath:))
    let spec: [String:Any] = ["Label":serviceLabel,"ProgramArguments":[exe.path,"serve"],"RunAtLoad":true,"KeepAlive":true,"LimitLoadToSessionType":"Aqua","EnvironmentVariables":environment,"WorkingDirectory":exe.deletingLastPathComponent().path,"StandardErrorPath":reviewHome.appendingPathComponent("service.log").path]
    try directory(reviewHome)
    try PropertyListSerialization.data(fromPropertyList:spec,format:.xml,options:0).write(to:plist,options:.atomic)
    _ = try run("/bin/launchctl",["enable",serviceTarget])
    if (try? run("/bin/launchctl",["print",serviceTarget])) != nil {
        _ = try run("/bin/launchctl",["bootout",serviceTarget])
    }
    _ = try run("/bin/launchctl",["bootstrap",domain,plist.path])
    print("Started BOOX Review. It will launch when you sign in.")
}
func stopService() throws {
    _ = try run("/bin/launchctl",["disable",serviceTarget])
    _ = try run("/bin/launchctl",["bootout",serviceTarget],check:false)
}

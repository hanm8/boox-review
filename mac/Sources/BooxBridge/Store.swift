import Foundation
import CryptoKit
import SQLite3
import ZIPFoundation

struct Failure: Error, CustomStringConvertible {
    let description: String
    init(_ text: String) { description = text }
}
let fm = FileManager.default
let env = ProcessInfo.processInfo.environment
let reviewHome = env["BOOX_REVIEW_STATE"].map { URL(fileURLWithPath: $0) } ??
    fm.homeDirectoryForCurrentUser.appendingPathComponent("Library/Application Support/BOOX Review")
let limit = 96 * 1024 * 1024
func sha(_ data: Data) -> String { SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined() }
func json(_ object: Any) throws -> Data { try JSONSerialization.data(withJSONObject: object) }
func directory(_ url: URL) throws {
    try fm.createDirectory(at: url, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
}

final class Store {
    private var db: OpaquePointer?
    private let state: URL
    private let routeToThread: (String,String) -> String
    init(root: URL = reviewHome, routeToThread: @escaping (String,String) -> String = Store.deliver) throws {
        self.state = root
        self.routeToThread = routeToThread
        try directory(state)
        guard sqlite3_open(state.appendingPathComponent("reviews.sqlite").path, &db) == SQLITE_OK else { throw Failure("Cannot open the review database") }
        sqlite3_busy_timeout(db, 10000)
        try query("CREATE TABLE IF NOT EXISTS reviews (id TEXT PRIMARY KEY, name TEXT, thread TEXT, digest TEXT)")
        try query("CREATE TABLE IF NOT EXISTS replies (id TEXT, revision TEXT, status TEXT, PRIMARY KEY(id,revision))")
    }
    deinit { sqlite3_close(db) }
    @discardableResult func query(_ sql: String, _ args: [String] = []) throws -> [[String]] {
        var statement: OpaquePointer?
        func error() -> Failure { Failure(String(cString: sqlite3_errmsg(db))) }
        guard sqlite3_prepare_v2(db,sql,-1,&statement,nil) == SQLITE_OK else { throw error() }
        defer { sqlite3_finalize(statement) }
        for (i, arg) in args.enumerated() {
            guard sqlite3_bind_text(statement, Int32(i+1),arg,-1,unsafeBitCast(-1,to: sqlite3_destructor_type.self)) == SQLITE_OK else { throw error() }
        }
        var rows = [[String]]()
        while true {
            switch sqlite3_step(statement) {
            case SQLITE_ROW: rows.append((0..<sqlite3_column_count(statement)).map { String(cString: sqlite3_column_text(statement,$0)) })
            case SQLITE_DONE: return rows
            default: throw error()
            }
        }
    }
    func send(file: URL, thread: String) throws {
        guard let uuid = UUID(uuidString: thread) else { throw Failure("Use --thread with the originating conversation UUID or set CODEX_THREAD_ID.") }
        guard ["png","jpg","jpeg","webp","md","markdown"].contains(file.pathExtension.lowercased()) else { throw Failure("Choose a screenshot or Markdown file.") }
        let content = try Data(contentsOf: file, options: .mappedIfSafe)
        guard (1...20*1024*1024).contains(content.count) else { throw Failure("The file must be between 1 byte and 20 MiB.") }
        let id = UUID().uuidString.replacingOccurrences(of:"-",with:"").lowercased()
        let folder = state.appendingPathComponent(id)
        try directory(folder)
        try content.write(to:folder.appendingPathComponent("original"),options:.atomic)
        try query("INSERT INTO reviews VALUES(?,?,?,?)",[id,file.lastPathComponent,uuid.uuidString.lowercased(),sha(content)])
        print("Queued \(file.lastPathComponent) for BOOX review (\(id)).")
    }
    func accept(id: String, body: Data) throws -> String {
        guard let review = try query("SELECT name,thread,digest FROM reviews WHERE id=?",[id]).first else { throw Failure("Unknown review") }
        let zip = try Archive(data:body,accessMode:.read)
        var files = [String:Data]()
        var remaining = limit
        for entry in zip {
            let name = entry.path
            guard entry.type == .file, files.count < 258, files[name] == nil,
                  name == "original" || name == "ink.json" || name.range(of:#"^page-[1-9][0-9]{0,4}\.png$"#,options:.regularExpression) != nil,
                  entry.uncompressedSize <= UInt64(remaining) else { throw Failure("Invalid review entry") }
            var data = Data()
            let crc = try zip.extract(entry) { chunk in
                guard chunk.count <= remaining else { throw Failure("Review exceeds size limit") }
                remaining -= chunk.count
                data.append(chunk)
            }
            guard data.count == entry.uncompressedSize, crc == entry.checksum else { throw Failure("Damaged review") }
            files[name] = data
        }
        struct Stroke: Decodable { let page: Int }
        guard let original = files["original"], let ink = files["ink.json"], sha(original) == review[2] else { throw Failure("Original mismatch") }
        let strokes = try JSONDecoder().decode([Stroke].self, from:ink)
        guard !strokes.isEmpty, strokes.allSatisfy({ (0..<99999).contains($0.page) }) else { throw Failure("Invalid ink pages") }
        let pages = Set(strokes.map { "page-\($0.page+1).png" })
        guard Set(files.keys) == pages.union(["ink.json","original"]),
              pages.allSatisfy({ files[$0]!.starts(with:[137,80,78,71,13,10,26,10]) }) else { throw Failure("Incomplete marked pages") }
        let version = sha(ink)
        if let status = try query("SELECT status FROM replies WHERE id=? AND revision=?",[id,version]).first?.first,
           ["queued","notifying"].contains(status) { return status }
        let folder = state.appendingPathComponent(id).appendingPathComponent(version)
        let source = folder.appendingPathComponent("source")
        try directory(source)
        try original.write(to:source.appendingPathComponent(review[0]),options:.atomic)
        for name in pages.union(["ink.json"]) { try files[name]!.write(to:folder.appendingPathComponent(name),options:.atomic) }
        try query("INSERT OR REPLACE INTO replies VALUES(?,?,?)",[id,version,"notifying"])
        let message = "The BOOX reader returned handwritten review feedback on \(review[0]). Open the annotated page PNGs in \(folder.path) and compare them with the unchanged original in its source folder. Read the marks in page order. Summarize the feedback and carry out changes the user clearly requested."
        let status = routeToThread(review[1], message)
        try query("UPDATE replies SET status=? WHERE id=? AND revision=?",[status,id,version])
        return status
    }
    static func deliver(thread: String, message: String) -> String {
        let p = Process()
        p.executableURL = URL(fileURLWithPath:env["BOOX_CODEX"] ?? "/opt/homebrew/bin/codex")
        p.arguments = ["queue","--thread",thread,"--message",message,"--resume"]
        p.standardOutput = FileHandle.nullDevice
        p.standardError = FileHandle.nullDevice
        let done = DispatchSemaphore(value:0)
        p.terminationHandler = { _ in done.signal() }
        do { try p.run() } catch { return "saved" }
        guard done.wait(timeout:.now()+40) == .success else {
            if p.isRunning { p.terminate() }
            return "notifying"
        }
        return p.terminationStatus == 0 ? "queued" : "saved"
    }
}

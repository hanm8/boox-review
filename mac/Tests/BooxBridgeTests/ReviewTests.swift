import XCTest
import ZIPFoundation
@testable import BooxBridge

final class ReviewTests: XCTestCase {
    func testReturnTargetsOriginalThreadAndDeduplicatesRetries() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at:root) }
        let thread = UUID().uuidString.lowercased()
        var messages = [String]()
        let store = try Store(root:root) { id,message in
            XCTAssertEqual(id,thread)
            messages.append(message)
            return "queued"
        }
        let original = Data("# Review me\n".utf8)
        let source = root.appendingPathComponent("with spaces.md")
        try original.write(to:source)
        try store.send(file:source,thread:thread)
        let id = try XCTUnwrap(store.query("SELECT id FROM reviews").first?.first)
        let ink = Data(#"[{"page":0,"points":[1,2,3,4]}]"#.utf8)
        let png = try XCTUnwrap(Data(base64Encoded:"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/l9sAAAAASUVORK5CYII="))
        func packet(_ source:Data) throws -> Data {
            let archive=try Archive(accessMode:.create)
            for (name,data) in [("original",source),("ink.json",ink),("page-1.png",png)] {
                try archive.addEntry(with:name,type:.file,uncompressedSize:Int64(data.count),compressionMethod:.deflate) { offset,size in
                    data.subdata(in:Int(offset)..<(Int(offset)+size))
                }
            }
            return try XCTUnwrap(archive.data)
        }
        XCTAssertThrowsError(try store.accept(id:id,body:packet(Data("different".utf8))))
        XCTAssertTrue(messages.isEmpty)
        let body=try packet(original)
        XCTAssertEqual(try store.accept(id:id,body:body),"queued")
        XCTAssertEqual(try store.accept(id:id,body:body),"queued")
        XCTAssertEqual(messages.count,1)
        let folder=root.appendingPathComponent(id).appendingPathComponent(sha(ink))
        XCTAssertTrue(messages[0].contains(folder.path))
        XCTAssertEqual(try Data(contentsOf:folder.appendingPathComponent("source/with spaces.md")),original)
        XCTAssertEqual(try Data(contentsOf:folder.appendingPathComponent("page-1.png")),png)
    }
}

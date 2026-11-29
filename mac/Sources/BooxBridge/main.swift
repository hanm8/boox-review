import AppKit
import Foundation
import Darwin

final class MenuApp: NSObject, NSApplicationDelegate, NSMenuDelegate {
    let server: Server
    let host: Host
    let store: Store
    private var item: NSStatusItem?
    private let status = NSMenuItem(title:"Starting…",action:nil,keyEquivalent:"")
    private let inbox = NSMenuItem(title:"",action:nil,keyEquivalent:"")

    init(host:Host, store:Store) throws {
        self.host=host;self.store=store
        server = try Server(host:host,store:store)
    }
    func applicationDidFinishLaunching(_ notification:Notification) {
        let menu = NSMenu(title:"BOOX Review")
        menu.delegate=self
        menu.addItem(withTitle:"BOOX Review",action:nil,keyEquivalent:"")
        menu.addItem(status);menu.addItem(inbox);menu.addItem(.separator())
        for (title,action) in [("Open Review Folder",#selector(openReviews)),("Reveal Pairing File…",#selector(pairingFile)),("Stop and Disable at Login",#selector(stop))] {
            let entry=menu.addItem(withTitle:title,action:action,keyEquivalent:"")
            entry.target=self
        }
        let icon=NSStatusBar.system.statusItem(withLength:NSStatusItem.squareLength)
        icon.autosaveName="BOOXReviewStatus"
        icon.button?.setAccessibilityLabel("BOOX Review")
        if let image=NSImage(systemSymbolName:"pencil.and.outline",accessibilityDescription:"BOOX Review") {
            image.isTemplate=true; icon.button?.image=image
        } else { icon.button?.title="B" }
        icon.button?.toolTip="BOOX Review";icon.menu=menu;item=icon
        server.start { [weak self] label in DispatchQueue.main.async {
            guard let self else { return }
            self.status.title=label
            self.item?.button?.toolTip="BOOX Review — "+label
            NSLog("BOOX Review: %@; menu bar item visible=%@, menu attached=%@", label,
                  self.item?.isVisible == true ? "yes" : "no",
                  self.item?.menu != nil ? "yes" : "no")
        } }
    }
    func menuNeedsUpdate(_ menu:NSMenu) {
        if let counts=try? store.query("SELECT (SELECT count(*) FROM reviews),(SELECT count(*) FROM replies)").first {
            inbox.title="\(counts[0]) reviews · \(counts[1]) returns"
        }
    }
    @objc func openReviews(){ NSWorkspace.shared.open(reviewHome) }
    @objc func pairingFile(){
        do { NSWorkspace.shared.activateFileViewerSelecting([try host.pair(host:nil)]) }
        catch { NSAlert(error:error).runModal() }
    }
    @objc func stop(){
        do { try stopService();NSApp.terminate(nil) }
        catch { NSAlert(error:error).runModal() }
    }
}

umask(0o077)
let args=Array(CommandLine.arguments.dropFirst())
do {
    switch args.first ?? "start" {
    case "serve":
        let app=NSApplication.shared
        app.setActivationPolicy(.accessory)
        let delegate=try MenuApp(host:Host(),store:Store())
        app.delegate=delegate
        withExtendedLifetime(delegate){app.run()}
    case "start": try startService()
    case "stop": try stopService()
    case "status": FileHandle.standardOutput.write(try run("/bin/launchctl",["print",serviceTarget]))
    case "pair":
        guard args.count==1 || (args.count==3 && args[1]=="--host") else { throw Failure("Usage: boox-bridge pair [--host address]") }
        print(try Host().pair(host:args.count==3 ? args[2]:nil).path)
    case "send":
        guard args.count==2 || (args.count==4 && args[2]=="--thread") else { throw Failure("Usage: boox-bridge send FILE [--thread UUID]") }
        try Store().send(file:URL(fileURLWithPath:args[1]),thread:args.count==4 ? args[3] : env["CODEX_THREAD_ID"] ?? "")
    default: throw Failure("Use start, stop, status, pair or send.")
    }
} catch {
    FileHandle.standardError.write(Data("BOOX Review: \(error)\n".utf8));exit(1)
}

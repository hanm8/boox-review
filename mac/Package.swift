// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "BooxBridge",
    platforms: [.macOS(.v13)],
    products: [.executable(name: "boox-bridge", targets: ["BooxBridge"])],
    dependencies: [.package(url: "https://github.com/weichsel/ZIPFoundation.git", exact: "0.9.20")],
    targets: [
        .executableTarget(name: "BooxBridge", dependencies: ["ZIPFoundation"]),
        .testTarget(name: "BooxBridgeTests", dependencies: ["BooxBridge", "ZIPFoundation"])
    ]
)

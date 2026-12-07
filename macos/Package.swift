// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "LiveSubMac",
    platforms: [
        .macOS(.v13)
    ],
    products: [
        .executable(name: "LiveSubMac", targets: ["LiveSubMac"])
    ],
    targets: [
        .executableTarget(
            name: "LiveSubMac",
            path: "Sources/LiveSubMac",
            swiftSettings: [
                .swiftLanguageMode(.v5)
            ],
            linkerSettings: [
                .linkedFramework("AppKit"),
                .linkedFramework("SwiftUI"),
                .linkedFramework("ScreenCaptureKit"),
                .linkedFramework("AVFoundation"),
                .linkedFramework("Speech"),
                .linkedFramework("CoreMedia")
            ]
        )
    ]
)

// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "LabMate",
    platforms: [
        .iOS(.v17)
    ],
    products: [
        .library(name: "LabMateNativeCore", targets: ["LabMateNativeCore"]),
        .library(name: "LabMateCore", targets: ["LabMateCore"]),
        .library(name: "LabMateUI", targets: ["LabMateUI"]),
        .library(name: "LabMateWidgets", targets: ["LabMateWidgets"])
    ],
    targets: [
        .target(
            name: "LabMateNativeCore",
            path: "Sources/LabMateNativeCore",
            publicHeadersPath: "include",
            cxxSettings: [
                .headerSearchPath("include")
            ]
        ),
        .target(
            name: "LabMateCore",
            dependencies: ["LabMateNativeCore"],
            path: "Sources/LabMateCore",
            linkerSettings: [
                .linkedLibrary("sqlite3")
            ]
        ),
        .target(
            name: "LabMateUI",
            dependencies: ["LabMateCore"],
            path: "Sources/LabMateUI"
        ),
        .target(
            name: "LabMateWidgets",
            dependencies: ["LabMateCore"],
            path: "Sources/LabMateWidgets"
        ),
        .testTarget(
            name: "LabMateTests",
            dependencies: ["LabMateCore", "LabMateNativeCore"],
            path: "Tests/LabMateTests"
        )
    ]
)

// swift-tools-version:5.9
import PackageDescription

// The rules of Tup's Training tab, without a screen or a strap. Ported from android/…/com/noop/train.
let package = Package(
    name: "TupTrain",
    platforms: [.macOS(.v13), .iOS(.v16), .watchOS(.v10)],
    products: [.library(name: "TupTrain", targets: ["TupTrain"])],
    dependencies: [.package(path: "../WhoopStore")],
    targets: [
        .target(name: "TupTrain", dependencies: ["WhoopStore"]),
        .testTarget(name: "TupTrainTests", dependencies: ["TupTrain"]),
    ]
)

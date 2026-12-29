# LabMate iOS

Native iOS port of LabMate (Swift 6, SwiftUI, iOS 17+). Phase 0 contains the
project skeleton, the C ABI native security core, and the Swift concurrency-safe
bridge.

## Requirements

- macOS with Xcode 16 or newer (iOS 17 SDK, Swift 6)
- [XcodeGen](https://github.com/yonaskolb/XcodeGen): `brew install xcodegen`

## Generate and run the Xcode project

```bash
xcodegen generate
open LabMate.xcodeproj
```

Select the `LabMate` scheme and an iOS 17+ simulator or device. For a physical
device set your `DEVELOPMENT_TEAM` under *Signing & Capabilities* for both the
`LabMate` app target and the `LabMateWidgetsExtension` target.

Bundle identifiers are `com.labmate.app` (app) and `com.labmate.app.widgets`
(widget extension). Version is `2.0.0` (build `1`). The OAuth callback URL
scheme is `labmate` (`labmate://oauth`).

Command-line build:

```bash
xcodegen generate
xcodebuild -project LabMate.xcodeproj \
  -scheme LabMate \
  -destination 'platform=iOS Simulator,name=iPhone 16' \
  build
```

## Swift Package Manager

The package exposes `LabMateNativeCore`, `LabMateCore`, `LabMateUI`, and
`LabMateWidgets`.

```bash
swift package describe
swift package resolve
swift build --target LabMateNativeCore
swift test
```

To build the libraries against the iOS SDK through the package scheme:

```bash
xcodebuild -scheme LabMateCore -destination 'generic/platform=iOS' build
```

The C++ core can also be syntax-checked independently on macOS/Linux:

```bash
clang++ -std=c++17 -Wall -Wextra -Werror \
  -I Sources/LabMateNativeCore/include \
  -c Sources/LabMateNativeCore/native_core.cpp -o /tmp/native_core.o
```

## Layout

- `Sources/LabMateNativeCore` — C ABI header and 1:1 C++ port of
  `native_core.cpp` (root/emulator and anti-debug checks, signature hash
  comparison, volatile secure zeroing, large JSON reader, background monitor).
- `Sources/LabMateCore/NativeCoreBridge.swift` — Sendable Swift 6 wrapper that
  frees every native allocation before returning.
- `Sources/LabMateApp/LabMateApp.swift` — `@main` SwiftUI entry point with OAuth
  URL handling, scene-phase lifecycle, and splash screen.
- `Sources/LabMateUI` / `Sources/LabMateWidgets` — root view and WidgetKit
  extension sources.
- `Tests/LabMateTests` — bridge and native C ABI tests.

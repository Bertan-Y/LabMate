# LabMate iOS

Native iOS port of **LabMate** built with **Swift 6**, **SwiftUI**, **WidgetKit**, and a **C++ Native Security Core** (`iOS 17+`). All **6 phases** are complete with full desktop/Android parity:

- **Phase 0:** SwiftPM + XcodeGen project architecture, C ABI native security core (`LabMateNativeCore`), and Swift 6 `Sendable` bridge.
- **Phase 1:** Core data models, Desktop/Android JSON parity bridge (`DesktopBridge`), SQLite/file repository (`LabMateRepository`), AES-256-GCM cryptography (`LabMateCrypto`), Keychain store, and immutable audit trail (`AuditTrailStore`).
- **Phase 2:** Google Drive OAuth 2.0 + PKCE (`DriveAuthManager`), pure REST v3 client (`DriveManager`), 3-way merge (`DriveMerge`), and bidirectional project/inventory sync (`DriveProjectSync`).
- **Phase 3 (3A–3D):** SwiftUI design system (`LabMateTheme`), core ViewModels (`LabMateViewModel`, `ExperimentViewModel`), Root `TabView` navigation, Home, Project Detail, Experiment, Notebook, Todo, Procedure, Timer, Settings, Profile, Logs, and Audit Log screens.
- **Phase 4:** Scientific tools — `LabMathEngine` (molarity, dilution, buffers, conversions), `QRProtocolShare`, `MicroplateScreen` (96-well plate designer), `PetriTrackerScreen`, and `BarcodeQRScannerScreen`.
- **Phase 5:** Built-in editors & assistant — `CalcEditorScreen` + `FormulaEngine`, `WriterEditorScreen` + `UndoRedoManager` (LaTeX/Markdown), and `VoiceAssistantScreen` + `VoiceCommandParser`.
- **Phase 6:** `WidgetKit` extension (`LabMateWidgets` — 5 interactive widgets), `WidgetSnapshotStore`, local notifications (`LabMateNotificationManager`), and deep-link routing (`labmate://`) integrated into `LabMateApp`.

## Requirements

- macOS with **Xcode 16+** (iOS 17+ SDK, Swift 6)
- [XcodeGen](https://github.com/yonaskolb/XcodeGen): `brew install xcodegen`

## Local Signing Configuration

Copy the excluded template before building for a physical device:

```bash
cp Config/Local.xcconfig.example Config/Local.xcconfig
```

Set your `DEVELOPMENT_TEAM` and `PRODUCT_BUNDLE_IDENTIFIER` (and configure *Signing & Capabilities* in Xcode for both `LabMate` and `LabMateWidgetsExtension`).

## Generate & Build the Xcode Project

```bash
xcodegen generate
open LabMate.xcodeproj
```

Command-line iOS Simulator build:

```bash
xcodegen generate
xcodebuild -project LabMate.xcodeproj \
  -scheme LabMate \
  -destination 'generic/platform=iOS Simulator' \
  CODE_SIGNING_ALLOWED=NO \
  build
```

## Swift Package Manager & Unit Tests

The package exposes `LabMateNativeCore`, `LabMateCore`, `LabMateUI`, `LabMateWidgets`, and `LabMateTests`:

```bash
swift package describe
xcodebuild test \
  -scheme LabMate-Package \
  -destination 'platform=iOS Simulator,name=iPhone 16' \
  -only-testing:LabMateTests
```

Independent C++ core syntax check (macOS / Linux):

```bash
clang++ -std=c++17 -Wall -Wextra -Werror \
  -I Sources/LabMateNativeCore/include \
  -c Sources/LabMateNativeCore/native_core.cpp -o /tmp/native_core.o
```

## Layout

- `Sources/LabMateNativeCore` — C ABI header & C++ native security core (integrity/anti-debug checks, volatile secure zeroing, large JSON reader).
- `Sources/LabMateCore` — Data models, parity bridge, Crypto/Keychain, Repository, AuditTrail, Drive OAuth2/REST sync, LabMathEngine, QRProtocolShare, FormulaEngine, UndoRedoManager, VoiceCommandParser, Notifications, and WidgetSnapshotStore.
- `Sources/LabMateUI` — SwiftUI Theme, ViewModels, Root Navigation, and all 16+ lab/editor/tool screens.
- `Sources/LabMateWidgets` — WidgetKit extension with 5 lab widgets.
- `Sources/LabMateApp` — `@main` SwiftUI entry point with OAuth2 & deep-link routing (`labmate://`).
- `Tests/LabMateTests` — Comprehensive unit tests covering native core, models parity, crypto/repository, Drive sync, lab tools, editors/assistant, and widgets/deep links.

## License

Licensed under the **PolyForm Noncommercial License 1.0.0** — see the root [`LICENSE`](../../LICENSE) file.

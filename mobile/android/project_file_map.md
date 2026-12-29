# LabMate Android Project File Map & Architecture Index

This index acts as a reference map for locating files, understanding their roles, and navigating the codebase.

---

## 📂 Core Architecture & Configuration

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/AndroidManifest.xml`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/AndroidManifest.xml) | Main Android Manifest: defines application permissions, registers Activities (`MainActivity`, `CalcEditorActivity`, `AlarmActivity`), Services (`VoiceAssistantService`), and Broadcast Receivers. |
| [`app/build.gradle.kts`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/build.gradle.kts) | App module dependency setup, Compose features, Vosk offline speech packages, JNI bindings, and ProGuard configuration. |
| [`app/proguard-rules.pro`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/proguard-rules.pro) | Aggressive obfuscation and optimization rules for release builds, retaining JNI bridges while stripping log strings. |
| [`build.gradle.kts`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/build.gradle.kts) | Top-level project build script. |
| [`settings.gradle.kts`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/settings.gradle.kts) | Project settings, repository settings, and modules declaration. |

---

## 🔒 Security & Native (C++ NDK) Layers

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/cpp/native_core.cpp`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/cpp/native_core.cpp) | Native C++ layer providing **RASP (Runtime Application Self-Protection)**: Root/Emulator detection, tracer detection (`anti-debugging`), memory sanitization (`RAM Zero-Out`), and cryptographic signature checking. |
| [`app/src/main/cpp/CMakeLists.txt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/cpp/CMakeLists.txt) | CMake config for building the native `native-core` library. |
| [`app/src/main/java/com/labmate/app/logic/NativeCoreHelper.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/NativeCoreHelper.kt) | Kotlin JNI interface bridging to `native_core.cpp`. |
| [`app/src/main/java/com/labmate/app/logic/EncryptionManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/EncryptionManager.kt) | Implements AES-256-GCM encryption/decryption routines. |
| [`app/src/main/java/com/labmate/app/logic/KeySyncManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/KeySyncManager.kt) | Manages Android Keystore hardware-backed encryption keys (`StrongBox` with `TEE` fallback). |
| [`app/src/main/java/com/labmate/app/logic/SecurityAuthManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/SecurityAuthManager.kt) | Electronic signature management utilizing `BiometricPrompt` with device credential fallback. |

---

## 🧪 Data & Persistence Layer

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/data/Models.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/data/Models.kt) | GSON compatible core domain models (`Project`, `TodoItem`, `NotebookEntry`, `Procedure`, `SampleMaster`, `WellEntry`, `Microplate`, etc.) marked as `@Stable` for Compose. |
| [`app/src/main/java/com/labmate/app/data/LabMateRepository.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/data/LabMateRepository.kt) | Primary repository handling local encrypted JSON database, I/O streaming, and Google Drive syncing integration. |
| [`app/src/main/java/com/labmate/app/data/ExperimentEntity.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/data/ExperimentEntity.kt) | Schema declarations dedicated to experiment modules. |
| [`app/src/main/java/com/labmate/app/data/TemplateRepository.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/data/TemplateRepository.kt) | Static templates repository (Microplates, LaTeX, Tube Racks structures). |

---

## 🧠 Business Logic, Parsers & Utilities

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/logic/DocumentManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/DocumentManager.kt) | Handles zero disk leakage (RAM-only stream) reading/writing of .docx, .xlsx, .doc, .xls, .odt, .ods, .tex. |
| [`app/src/main/java/com/labmate/app/logic/DriveManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/DriveManager.kt) | Google Drive API coordinator for cloud synchronization and folder layout. |
| [`app/src/main/java/com/labmate/app/logic/SecureDriveWrapper.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/SecureDriveWrapper.kt) | Encrypts filenames and metadata on Google Drive to maintain zero-knowledge storage. |
| [`app/src/main/java/com/labmate/app/logic/AuditLogger.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/AuditLogger.kt) | 21 CFR Part 11 compliant append-only log recorder secured by cryptographic hashing. |
| [`app/src/main/java/com/labmate/app/logic/AnomalyDetector.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/AnomalyDetector.kt) | Runs local statistical Z-Score calculations on tabular spreadsheet values to alert on outliers. |
| [`app/src/main/java/com/labmate/app/logic/DiffManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/DiffManager.kt) | Tracks file versioning and calculates line diffs (`java-diff-utils`). |
| [`app/src/main/java/com/labmate/app/logic/LatexManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/LatexManager.kt) | Formats and exports notes/procedures to LaTeX syntax, mapping smart references. |
| [`app/src/main/java/com/labmate/app/logic/BibParser.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/BibParser.kt) | Parses BibTeX reference databases (`.bib`) to select and insert references into editor fields. |
| [`app/src/main/java/com/labmate/app/logic/LabDataParser.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/LabDataParser.kt) | Parses instrument logs (XML and TSV formats) to extract scientific readings. |
| [`app/src/main/java/com/labmate/app/logic/BluetoothHardwareBridge.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/BluetoothHardwareBridge.kt) | Connects to Bluetooth lab scales/instruments, parses raw streams, and returns weight measurements. |
| [`app/src/main/java/com/labmate/app/logic/OcrManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/OcrManager.kt) | OCR scanner wrapper powered by Google ML Kit for offline image-to-text processing. |
| [`app/src/main/java/com/labmate/app/logic/preferences/SettingsManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/preferences/SettingsManager.kt) | Persists user settings (i18n locale, encryption defaults, and custom vocal command hotkeys). |

---

## 🎙️ Offline Voice Assistant & Audio System

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/logic/VoiceAssistantService.kt`](file:///home/bertanyurteri/python%20projeler/vibe coding app/labmateandroid/app/src/main/java/com/labmate/app/logic/VoiceAssistantService.kt) | Foreground Service managing continuous microphone capture using the Vosk engine. |
| [`app/src/main/java/com/labmate/app/logic/VoiceAssistantManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe coding app/labmateandroid/app/src/main/java/com/labmate/app/logic/VoiceAssistantManager.kt) | Instantiates Vosk engine, coordinates audio sleep-wake states, and binds lifecycle components. |
| [`app/src/main/java/com/labmate/app/logic/CommandParser.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/CommandParser.kt) | Main command intent interpreter (regex, hotkeys, custom vocabulary maps). |
| [`app/src/main/java/com/labmate/app/assistant/LabMathEngine.kt`](file:///home/bertanyurteri/python%20projeler/vibe coding app/labmateandroid/app/src/main/java/com/labmate/app/assistant/LabMathEngine.kt) | Scientific equation parser evaluating dilutions, molarities, and units (`exp4j`). |
| [`app/src/main/java/com/labmate/app/assistant/TextToSpeechManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe coding app/labmateandroid/app/src/main/java/com/labmate/app/assistant/TextToSpeechManager.kt) | Controls spoken feedback queues, slowing speech during critical lab readings. |
| [`app/src/main/java/com/labmate/app/assistant/NotebookReader.kt`](file:///home/bertanyurteri/python%20projeler/vibe coding app/labmateandroid/app/src/main/java/com/labmate/app/assistant/NotebookReader.kt) | Navigates and synthesizes spoken text summaries of laboratory notebook files. |
| [`app/src/main/java/com/labmate/app/assistant/ProcedureReader.kt`](file:///home/bertanyurteri/python%20projeler/vibe coding app/labmateandroid/app/src/main/java/com/labmate/app/assistant/ProcedureReader.kt) | Reads procedure steps out loud, reacting to hands-free command iterations. |

---

## 🚨 Emergency Alerts & Notifications

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/logic/emergency/EmergencySyncManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/emergency/EmergencySyncManager.kt) | Polling manager that queries Google Drive `alerts.json` metadata profiles. |
| [`app/src/main/java/com/labmate/app/logic/emergency/EmergencyPollingWorker.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/emergency/EmergencyPollingWorker.kt) | Background scheduler (`WorkManager`) checking for active lab safety alerts. |
| [`app/src/main/java/com/labmate/app/logic/emergency/EmergencyNotificationHelper.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/logic/emergency/EmergencyNotificationHelper.kt) | Builds high-priority, lock screen wake-up visual alerts and alarms (`labmate://` links). |
| [`app/src/main/java/com/labmate/app/notifications/NotificationHelper.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/notifications/NotificationHelper.kt) | General notifications manager. |
| [`app/src/main/java/com/labmate/app/notifications/TaskReminderReceiver.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/notifications/TaskReminderReceiver.kt) | Broadcast Receiver firing due-date push warnings. |
| [`app/src/main/java/com/labmate/app/logic/receiver/TimerReceiver.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/logic/receiver/TimerReceiver.kt) | Receives timer alert signals and displays notifications. |

---

## 🎨 UI Presentation Layer (Screens & Themes)

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/MainActivity.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/MainActivity.kt) | Application entrance: controls deep linking, initializes splash components, and prevents screenshot capturing via `FLAG_SECURE`. |
| [`app/src/main/java/com/labmate/app/ui/activities/AlarmActivity.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/activities/AlarmActivity.kt) | Fullscreen overlay Activity triggered on elapsed timers (demands physical action to stop). |
| [`app/src/main/java/com/labmate/app/ui/screens/HomeScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/HomeScreen.kt) | Project directory screen featuring Google Drive sync states, filters, and biometric deletions. |
| [`app/src/main/java/com/labmate/app/ui/screens/ProjectDetailScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/ProjectDetailScreen.kt) | Multi-tab dashboard containing bottom sub-nav triggers and emergency activation panels. |
| [`app/src/main/java/com/labmate/app/ui/screens/EditorScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/EditorScreen.kt) | Universal document canvas hosting rich text formatting, plates configuration, and spreadsheets. |
| [`app/src/main/java/com/labmate/app/ui/screens/NotebookDetailScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/NotebookDetailScreen.kt) | Notebook logs manager featuring microphone dictation inputs and auto-highlighted citations. |
| [`app/src/main/java/com/labmate/app/ui/screens/ProcedureScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/ProcedureScreen.kt) | Procedure builder and runtime protocol engine displaying step indicators and starting timers. |
| [`app/src/main/java/com/labmate/app/ui/screens/ExperimentDetailScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/ExperimentDetailScreen.kt) | Segmented controller interface displaying setups, runs, and local results. |
| [`app/src/main/java/com/labmate/app/ui/screens/VoiceOnboardingScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/VoiceOnboardingScreen.kt) | Hands-free audio setup calibration, verifying local speech parsing capabilities. |
| [`app/src/main/java/com/labmate/app/ui/screens/SettingsScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/SettingsScreen.kt) | User configuration settings (i18n locale settings, DB toggle switches, and voice training resets). |
| [`app/src/main/java/com/labmate/app/ui/screens/AuditLogScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/AuditLogScreen.kt) | Secure list showing append-only action logs and hash validation flags. |
| [`app/src/main/java/com/labmate/app/ui/screens/TimerScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/TimerScreen.kt) | Full-screen countdown timers with circular duration representations. |
| [`app/src/main/java/com/labmate/app/ui/screens/TodoDetailScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/TodoDetailScreen.kt) | Interface details for specific task objects, attachments, photos, and alarms. |
| [`app/src/main/java/com/labmate/app/ui/screens/LogsScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/screens/LogsScreen.kt) | UI console debugging viewer displaying raw framework error streams. |

---

## 🎨 UI Components & Views

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/ui/components/GlobalScannerHub.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/components/GlobalScannerHub.kt) | Barcode scanner handler, scanning labels and loading matching notebooks/samples. |
| [`app/src/main/java/com/labmate/app/ui/components/MicroplateViewer.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/components/MicroplateViewer.kt) | Interactive Compose grid viewer showing wells and data values, including a Heatmap render mode. |
| [`app/src/main/java/com/labmate/app/ui/components/TubeRackViewer.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/components/TubeRackViewer.kt) | Renders dynamically-sized lab tube rack setups. |
| [`app/src/main/java/com/labmate/app/ui/components/SpreadsheetEditor.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/components/SpreadsheetEditor.kt) | Custom Compose view handling formulas, cells comments, and basic sheets properties. |
| [`app/src/main/java/com/labmate/app/ui/components/RichTextEditor.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/components/RichTextEditor.kt) | WYSIWYG text document wrapper based on Quill.js integration. |
| [`app/src/main/java/com/labmate/app/ui/components/VoiceEffects.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/components/VoiceEffects.kt) | Visual voice feedback showing animated pulse rings representing volume intensity. |
| [`app/src/main/java/com/labmate/app/ui/theme/Color.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/theme/Color.kt) | Material 3 light/dark colors. |
| [`app/src/main/java/com/labmate/app/ui/theme/Theme.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/theme/Theme.kt) | Setup wrapper for Material Theme setups. |
| [`app/src/main/java/com/labmate/app/ui/theme/Type.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/theme/Type.kt) | Typography settings. |

### 🧫 Microplate UI System

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/ui/microplate/MicroplateScreen.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/microplate/MicroplateScreen.kt) | Main entry screen for microplate management. |
| [`app/src/main/java/com/labmate/app/ui/microplate/components/MicroplateGrid.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/microplate/components/MicroplateGrid.kt) | Grid layout definitions matching specific constraints for 12, 24, 48, and 96-well plate formats. |
| [`app/src/main/java/com/labmate/app/ui/microplate/components/WellItem.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/microplate/components/WellItem.kt) | Highly interactive individual well component with hover effects, inner shadows, and multi-state rendering. |
| [`app/src/main/java/com/labmate/app/ui/microplate/components/PlateFormatSelector.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/microplate/components/PlateFormatSelector.kt) | Horizontal button group for toggling between plate formats (12, 24, 48, 96). |
| [`app/src/main/java/com/labmate/app/ui/microplate/components/WellDetailPanel.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/ui/microplate/components/WellDetailPanel.kt) | Bottom-anchored detail and configuration panel (WellBottomSheet) for specific well editing. |

---

## 📝 Custom Editors (XML-Based & Canvas Views)

### 📊 Calc (Electronics Spreadsheets)

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/editor/calc/CalcEditorActivity.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/calc/CalcEditorActivity.kt) | XML/Activity spreadsheet entry point coordinating formula parsing, cells navigation, and document loading. |
| [`app/src/main/java/com/labmate/app/editor/calc/view/SpreadsheetGridView.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/calc/view/SpreadsheetGridView.kt) | High-performance custom View drawing cells grid, text alignments, borders, and selected grids via Canvas API. |
| [`app/src/main/java/com/labmate/app/editor/calc/FormatCellsDialogFragment.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/calc/FormatCellsDialogFragment.kt) | Segmented formatting settings (Numbers representation, borders, font face, alignment). |
| [`app/src/main/java/com/labmate/app/editor/calc/FunctionWizardDialogFragment.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/calc/FunctionWizardDialogFragment.kt) | Helps users build formulas (SUM, AVERAGE, standard deviations) showing arguments metadata details. |
| [`app/src/main/java/com/labmate/app/editor/calc/model/CalcModels.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/calc/model/CalcModels.kt) | Spreadsheet models (Cell values, formulas, CellStyles, row heights, sheet sheets). |
| [`app/src/main/java/com/labmate/app/editor/calc/logic/FormulaEngine.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/calc/logic/FormulaEngine.kt) | Evaluator and dependency graph engine parsing sheet formulas, checking cycles, and calculating parameters. |
| [`app/src/main/java/com/labmate/app/editor/calc/logic/FunctionMetadata.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/calc/logic/FunctionMetadata.kt) | Holds documentation, signature types, and argument details of mathematical and statistical functions. |

### ✍️ Writer (Word Processor)

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/main/java/com/labmate/app/editor/writer/WriterEditorActivity.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/writer/WriterEditorActivity.kt) | Coordinates canvas documents edit sessions, styles toolbar, find/replace overlays, and exports. |
| [`app/src/main/java/com/labmate/app/editor/writer/view/PageCanvasView.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/writer/view/PageCanvasView.kt) | Canvas-drawn pagination View formatting lines, floating images, vector structures, and charts. |
| [`app/src/main/java/com/labmate/app/editor/writer/view/TableGridSelector.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/writer/view/TableGridSelector.kt) | Displays hover-active selector popup mapping row x column sizes for instant document insertions. |
| [`app/src/main/java/com/labmate/app/editor/writer/logic/UndoRedoManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/writer/logic/UndoRedoManager.kt) | State history stack tracking document text segments and formatting differences. |
| [`app/src/main/java/com/labmate/app/editor/writer/logic/SpellCheckManager.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/writer/logic/SpellCheckManager.kt) | Bridges to Android's built-in spellcheck mechanisms to underline spelling mistakes. |
| [`app/src/main/java/com/labmate/app/editor/writer/model/`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/main/java/com/labmate/app/editor/writer/model/) | Writer element structures: `TableModels.kt`, `GraphicModels.kt` (lines, circles), `StyleModels.kt` (paragraphs), `StyleData.kt`, `WriterModels.kt` (document contents). |

---

## 🧪 Testing Modules

| File Path | Description / Role |
| :--- | :--- |
| [`app/src/test/java/com/labmate/app/logic/CryptoSecurityTest.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/test/java/com/labmate/app/logic/CryptoSecurityTest.kt) | Local JUnit test checking crypto safety: IV uniqueness, PBKDF2 strength, AEAD integrity tags. |
| [`app/src/androidTest/java/com/labmate/app/logic/CryptoHardwareSecurityTest.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/androidTest/java/com/labmate/app/logic/CryptoHardwareSecurityTest.kt) | Instrumented Android test verifying Keystore security levels (TEE or StrongBox requirements). |
| [`app/src/androidTest/java/com/labmate/app/logic/RASPRedTeamTest.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/androidTest/java/com/labmate/app/logic/RASPRedTeamTest.kt) | Instrumented test simulating RASP triggers (root environments, memory hook, trace files, signing anomalies). |
| [`app/src/test/java/com/labmate/app/logic/DocumentManagerTest.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/test/java/com/labmate/app/logic/DocumentManagerTest.kt) | Verifies document parsing, template building, and serialization. |
| [`app/src/test/java/com/labmate/app/logic/CommandParserTest.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/test/java/com/labmate/app/logic/CommandParserTest.kt) | Tests voice assistant parser regex rules and dilution intent engines. |
| [`app/src/androidTest/java/com/labmate/app/ui/screens/HomeScreenTest.kt`](file:///home/bertanyurteri/python%20projeler/vibe%20coding%20app/labmateandroid/app/src/androidTest/java/com/labmate/app/ui/screens/HomeScreenTest.kt) | Compose rules testing list render properties, swipe activities, and dialog elements. |

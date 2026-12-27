import SwiftUI
#if canImport(AVFoundation)
import AVFoundation
#endif
#if canImport(UIKit)
import UIKit
#endif

import LabMateCore

// MARK: - Tarama Sonucu

private enum ScanMatchResult: Equatable {
    case protocolPayload(Procedure)
    case sampleMatch(project: Project, sample: SampleMaster)
    case unknownCode(String)
}

// MARK: - BarcodeQRScannerScreen

/// Gerçek kamera (`AVCaptureSession` + `AVCaptureMetadataOutput`) ve simülatör/manuel
/// kod girişi destekli Barkod / QR Tarayıcı ekranı.
///
/// Taranan kodu otomatik olarak `QRProtocolShare` protokolüne veya projelerdeki
/// `SampleMaster.sampleCode` kayıtlarına eşler; ayrıca mevcut prosedürlerden QR üretir.
@MainActor
public struct BarcodeQRScannerScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var useCameraMode = true
    @State private var manualCode = ""
    @State private var lastScannedCode: String?
    @State private var matchResult: ScanMatchResult?
    @State private var selectedImportProjectId: String = ""
    @State private var statusBanner: String?
    @State private var showQRShareSheet = false

    public init(viewModel: LabMateViewModel) {
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var isCameraAvailable: Bool {
        #if targetEnvironment(simulator)
        return false
        #elseif canImport(AVFoundation)
        return AVCaptureDevice.default(for: .video) != nil
        #else
        return false
        #endif
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Picker("Mod", selection: $useCameraMode) {
                    Text("Kamera").tag(true)
                    Text("Manuel Giriş").tag(false)
                }
                .pickerStyle(.segmented)

                if useCameraMode && isCameraAvailable {
                    cameraPreviewCard
                } else {
                    manualEntryCard
                }

                if let banner = statusBanner, !banner.isEmpty {
                    HStack(spacing: 8) {
                        Image(systemName: "checkmark.circle.fill")
                            .foregroundStyle(colors.ok)
                        Text(banner)
                            .font(.caption)
                            .foregroundStyle(colors.text)
                        Spacer()
                    }
                    .padding(12)
                    .background(colors.ok.opacity(0.14))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                }

                if let result = matchResult {
                    matchResultCard(result)
                }
            }
            .padding(16)
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Barkod / QR Tarayıcı")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showQRShareSheet = true
                } label: {
                    Label("QR Üret", systemImage: "qrcode")
                        .foregroundStyle(colors.accent)
                }
                .accessibilityLabel("Prosedür QR Kodu Üret")
            }
        }
        .onAppear {
            if !isCameraAvailable {
                useCameraMode = false
            }
            if selectedImportProjectId.isEmpty, let first = viewModel.projects.first {
                selectedImportProjectId = first.id
            }
        }
        .sheet(isPresented: $showQRShareSheet) {
            QRProtocolGeneratorSheet(projects: viewModel.projects, colors: colors)
        }
    }

    // MARK: - Kamera & Manuel Giriş

    @ViewBuilder
    private var cameraPreviewCard: some View {
        #if canImport(AVFoundation) && canImport(UIKit)
        ZStack(alignment: .bottom) {
            AVCameraScannerView { scanned in
                handleScannedCode(scanned)
            }
            .frame(height: 280)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(
                RoundedRectangle(cornerRadius: 16)
                    .stroke(colors.accent, lineWidth: 2)
            )

            Text("QR veya barkodu çerçeve içine hizalayın")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(.black.opacity(0.6))
                .clipShape(Capsule())
                .padding(.bottom, 12)
        }
        #else
        manualEntryCard
        #endif
    }

    private var manualEntryCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "qrcode.viewfinder")
                    .foregroundStyle(colors.accent)
                Text(isCameraAvailable ? "Manuel Kod Girişi" : "Simülatör / Manuel Kod Girişi")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.text)
            }

            TextField("Örnek kodu (örn. A7K2) veya LABMATE:PROC:... metni", text: $manualCode, axis: .vertical)
                .font(.system(.caption, design: .monospaced))
                .lineLimit(2...4)
                .textFieldStyle(.roundedBorder)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)

            Button {
                handleScannedCode(manualCode)
            } label: {
                Label("Kodu Tara / Eşleştir", systemImage: "magnifyingglass")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.onPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(colors.accent)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
            }
            .buttonStyle(.plain)
            .disabled(manualCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(colors.border, lineWidth: 1))
    }

    // MARK: - Eşleştirme Sonucu Kartı

    @ViewBuilder
    private func matchResultCard(_ result: ScanMatchResult) -> some View {
        switch result {
        case .protocolPayload(let procedure):
            VStack(alignment: .leading, spacing: 10) {
                Label("Protokol QR Kodu Algılandı", systemImage: "list.bullet.clipboard.fill")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(colors.ok)

                Text(procedure.ad.isEmpty ? "İsimsiz Prosedür" : procedure.ad)
                    .font(.headline)
                    .foregroundStyle(colors.text)

                Text("\(procedure.protocolSteps.count) adım · \(procedure.malzemeler.count) malzeme · \(procedure.beklemeler.count) zamanlayıcı")
                    .font(.caption)
                    .foregroundStyle(colors.text2)

                if !viewModel.projects.isEmpty {
                    Picker("Hedef Proje", selection: $selectedImportProjectId) {
                        ForEach(viewModel.projects) { proj in
                            Text(proj.ad.isEmpty ? proj.id : proj.ad).tag(proj.id)
                        }
                    }
                    .pickerStyle(.menu)

                    Button {
                        let targetProjectId = selectedImportProjectId
                        Task {
                            await viewModel.addProcedure(projectId: targetProjectId, procedure: procedure)
                            statusBanner = "\"\(procedure.ad)\" prosedürü projeye aktarıldı."
                        }
                    } label: {
                        Label("Projeye İçe Aktar", systemImage: "square.and.arrow.down")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.onPrimary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                            .background(colors.accent)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(14)
            .background(colors.background2)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(colors.ok, lineWidth: 1.5))

        case .sampleMatch(let project, let sample):
            VStack(alignment: .leading, spacing: 10) {
                Label("Örnek Eşleşti", systemImage: "testtube.2")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(colors.accent)

                HStack {
                    Text(sample.sampleCode)
                        .font(.system(size: 14, weight: .bold, design: .monospaced))
                        .foregroundStyle(colors.onPrimary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(colors.accent)
                        .clipShape(RoundedRectangle(cornerRadius: 6))

                    Text(sample.description)
                        .font(.headline)
                        .foregroundStyle(colors.text)
                }

                Text("Proje: \(project.ad)")
                    .font(.caption)
                    .foregroundStyle(colors.text2)

                if !sample.location.isEmpty {
                    Label("Konum: \(sample.location)", systemImage: "mappin.and.ellipse")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                }

                NavigationLink {
                    ProjectDetailScreen(projectId: project.id, viewModel: viewModel)
                } label: {
                    Label("Projeye Git", systemImage: "arrow.right.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(colors.accent)
                }
            }
            .padding(14)
            .background(colors.background2)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(colors.accent, lineWidth: 1.5))

        case .unknownCode(let raw):
            VStack(alignment: .leading, spacing: 8) {
                Label("Eşleşme Bulunamadı", systemImage: "questionmark.circle")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(colors.warning)
                Text(raw)
                    .font(.system(.caption, design: .monospaced))
                    .foregroundStyle(colors.text2)
                    .textSelection(.enabled)
            }
            .padding(14)
            .background(colors.background2)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(colors.warning, lineWidth: 1))
        }
    }

    // MARK: - Kod Çözümleme

    private func handleScannedCode(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        lastScannedCode = trimmed

        if QRProtocolShare.isProtocolPayload(trimmed), let proc = try? QRProtocolShare.decode(trimmed) {
            matchResult = .protocolPayload(proc)
            return
        }

        let upper = trimmed.uppercased()
        for project in viewModel.projects {
            if let sample = project.samples.first(where: { $0.sampleCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() == upper }) {
                matchResult = .sampleMatch(project: project, sample: sample)
                return
            }
        }

        if let proc = try? QRProtocolShare.decode(trimmed) {
            matchResult = .protocolPayload(proc)
            return
        }

        matchResult = .unknownCode(trimmed)
    }
}

// MARK: - QR Protokol Üretici Sheet

private struct QRProtocolGeneratorSheet: View {
    let projects: [Project]
    let colors: LabMatePalette
    @Environment(\.dismiss) private var dismiss

    @State private var selectedProcedureId: String = ""

    private var allProcedures: [Procedure] {
        projects.flatMap(\.procedures)
    }

    private var selectedProcedure: Procedure? {
        allProcedures.first { $0.id == selectedProcedureId } ?? allProcedures.first
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    if allProcedures.isEmpty {
                        Text("QR üretilecek kayıtlı prosedür bulunamadı.")
                            .foregroundStyle(.secondary)
                            .padding(.top, 40)
                    } else {
                        Picker("Prosedür Seç", selection: $selectedProcedureId) {
                            ForEach(allProcedures) { proc in
                                Text(proc.ad).tag(proc.id)
                            }
                        }
                        .pickerStyle(.menu)

                        if let proc = selectedProcedure,
                           let payload = try? QRProtocolShare.encode(proc) {
                            #if canImport(CoreImage) && canImport(UIKit)
                            if let cgImage = QRProtocolShare.generateQRCodeImage(from: payload, scale: 8) {
                                Image(uiImage: UIImage(cgImage: cgImage))
                                    .interpolation(.none)
                                    .resizable()
                                    .scaledToFit()
                                    .frame(width: 220, height: 220)
                                    .padding(16)
                                    .background(Color.white)
                                    .clipShape(RoundedRectangle(cornerRadius: 16))
                            }
                            #endif

                            Text(proc.ad)
                                .font(.headline)
                            Text("\(payload.utf8.count) bayt · \(proc.protocolSteps.count) adım")
                                .font(.caption)
                                .foregroundStyle(.secondary)

                            ShareLink(item: payload) {
                                Label("QR Metnini Paylaş", systemImage: "square.and.arrow.up")
                                    .font(.subheadline.weight(.semibold))
                                    .padding(.horizontal, 16)
                                    .padding(.vertical, 10)
                                    .background(colors.accent)
                                    .foregroundStyle(colors.onPrimary)
                                    .clipShape(RoundedRectangle(cornerRadius: 12))
                            }
                        }
                    }
                }
                .padding(16)
            }
            .navigationTitle("Prosedür QR Paylaş")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Kapat") { dismiss() }
                }
            }
            .onAppear {
                if selectedProcedureId.isEmpty, let first = allProcedures.first {
                    selectedProcedureId = first.id
                }
            }
        }
    }
}

// MARK: - AVFoundation Kamera Sarmalayıcısı

#if canImport(AVFoundation) && canImport(UIKit)
private struct AVCameraScannerView: UIViewControllerRepresentable {
    let onCodeScanned: @MainActor (String) -> Void

    func makeUIViewController(context: Context) -> ScannerViewController {
        let vc = ScannerViewController()
        vc.onCodeScanned = onCodeScanned
        return vc
    }

    func updateUIViewController(_ uiViewController: ScannerViewController, context: Context) {}
}

@MainActor
private final class ScannerViewController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
    var onCodeScanned: (@MainActor (String) -> Void)?
    private let captureSession = AVCaptureSession()
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var lastDeliveredCode: String?

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        configureSession()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.layer.bounds
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        let session = captureSession
        DispatchQueue.global(qos: .userInitiated).async {
            if !session.isRunning {
                session.startRunning()
            }
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        let session = captureSession
        DispatchQueue.global(qos: .userInitiated).async {
            if session.isRunning {
                session.stopRunning()
            }
        }
    }

    private func configureSession() {
        guard let device = AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: device),
              captureSession.canAddInput(input) else {
            return
        }
        captureSession.addInput(input)

        let output = AVCaptureMetadataOutput()
        guard captureSession.canAddOutput(output) else { return }
        captureSession.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: DispatchQueue.main)
        output.metadataObjectTypes = [.qr, .ean13, .ean8, .code128, .code39, .dataMatrix]

        let preview = AVCaptureVideoPreviewLayer(session: captureSession)
        preview.videoGravity = .resizeAspectFill
        preview.frame = view.layer.bounds
        view.layer.addSublayer(preview)
        previewLayer = preview
    }

    nonisolated func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        guard let readable = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
              let code = readable.stringValue else {
            return
        }
        Task { @MainActor [weak self] in
            guard let self, self.lastDeliveredCode != code else { return }
            self.lastDeliveredCode = code
            self.onCodeScanned?(code)
        }
    }
}
#endif

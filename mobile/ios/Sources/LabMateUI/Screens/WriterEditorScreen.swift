import SwiftUI
#if canImport(WebKit)
import WebKit
#endif

import LabMateCore

/// Markdown / LaTeX bilimsel belge yazıcı — `UndoRedoManager`, hızlı sembol çubuğu,
/// `WKWebView` canlı HTML önizleme, seçili projeye Lab Defteri notu olarak kaydetme ve `ShareLink` içerir.
@MainActor
public struct WriterEditorScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors
    @Environment(\.colorScheme) private var colorScheme

    @State private var documentText = "# Deney Raporu\n\n- **Amaç:** \n- **Sıcaklık:** 37 °C\n- **Formül:** \\frac{C_2 \\times V_2}{C_1}\n"
    @State private var undoRedo = UndoRedoManager<String>(maxCapacity: 200)
    @State private var showPreview = false
    @State private var selectedProjectId: String = ""
    @State private var statusBanner: String?

    public init(viewModel: LabMateViewModel) {
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    public var body: some View {
        VStack(spacing: 0) {
            modeAndProjectBar
            if !showPreview {
                scientificSymbolsBar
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
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(colors.ok.opacity(0.14))
            }

            Divider().overlay(colors.border)

            if showPreview {
                previewContent
            } else {
                TextEditor(text: $documentText)
                    .font(.system(size: 14, design: .monospaced))
                    .padding(12)
                    .scrollContentBackground(.hidden)
                    .background(colors.background)
                    .foregroundStyle(colors.text)
                    .onChange(of: documentText) { oldValue, newValue in
                        if oldValue != newValue {
                            undoRedo.saveState(oldValue)
                        }
                    }
            }
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Writer / LaTeX Editörü")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button {
                    if let prev = undoRedo.undo(current: documentText) {
                        documentText = prev
                    }
                } label: {
                    Image(systemName: "arrow.uturn.backward")
                }
                .disabled(!undoRedo.canUndo)
                .accessibilityLabel("Geri Al")

                Button {
                    if let next = undoRedo.redo(current: documentText) {
                        documentText = next
                    }
                } label: {
                    Image(systemName: "arrow.uturn.forward")
                }
                .disabled(!undoRedo.canRedo)
                .accessibilityLabel("Yinele")

                ShareLink(item: documentText) {
                    Image(systemName: "square.and.arrow.up")
                }
                .accessibilityLabel("Belgeyi Paylaş")
            }
        }
        .onAppear {
            if selectedProjectId.isEmpty, let first = viewModel.projects.first {
                selectedProjectId = first.id
            }
        }
    }

    // MARK: - Üst Çubuklar

    private var modeAndProjectBar: some View {
        VStack(spacing: 8) {
            HStack(spacing: 10) {
                Picker("Görünüm", selection: $showPreview) {
                    Text("Yaz").tag(false)
                    Text("Önizleme").tag(true)
                }
                .pickerStyle(.segmented)

                Button {
                    saveToLabNotebook()
                } label: {
                    Label("Deftere Kaydet", systemImage: "book.pages")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.onPrimary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                        .background(selectedProjectId.isEmpty ? colors.text3 : colors.accent)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .disabled(selectedProjectId.isEmpty || documentText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }

            if !viewModel.projects.isEmpty {
                HStack {
                    Text("Hedef Proje:")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                    Picker("Proje", selection: $selectedProjectId) {
                        ForEach(viewModel.projects) { proj in
                            Text(proj.ad.isEmpty ? proj.id : proj.ad).tag(proj.id)
                        }
                    }
                    .pickerStyle(.menu)
                    Spacer()
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(colors.background2)
    }

    private var scientificSymbolsBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(MarkdownLatexHelper.scientificSnippets) { snippet in
                    Button {
                        undoRedo.saveState(documentText)
                        documentText += snippet.insertion
                    } label: {
                        Text(snippet.label)
                            .font(.system(size: 12, weight: .semibold, design: .monospaced))
                            .foregroundStyle(colors.accent)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(colors.accentDim)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12)
            .padding(.bottom, 8)
        }
        .background(colors.background2)
    }

    @ViewBuilder
    private var previewContent: some View {
        let html = MarkdownLatexHelper.renderHTML(markdown: documentText, isDark: colorScheme == .dark)
        #if canImport(WebKit) && canImport(UIKit)
        MarkdownWebPreview(html: html)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        #else
        ScrollView {
            Text(documentText)
                .font(.body)
                .foregroundStyle(colors.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
        }
        #endif
    }

    // MARK: - Kayıt

    private func saveToLabNotebook() {
        let trimmed = documentText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !selectedProjectId.isEmpty, !trimmed.isEmpty else { return }
        let targetId = selectedProjectId
        let entry = NotebookEntry(note: trimmed)
        Task {
            await viewModel.addNotebookEntry(projectId: targetId, entry: entry)
            statusBanner = "Belge Lab Defteri notu olarak kaydedildi."
        }
    }
}

// MARK: - WKWebView Sarmalayıcısı

#if canImport(WebKit) && canImport(UIKit)
private struct MarkdownWebPreview: UIViewRepresentable {
    let html: String

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.isOpaque = false
        webView.backgroundColor = .clear
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        uiView.loadHTMLString(html, baseURL: nil)
    }
}
#endif

import SwiftUI

import LabMateCore

public struct LabMateRootView: View {
    @State private var searchText = ""

    public init() {}

    public var body: some View {
        NavigationStack {
            List {
                Section("Çalışma Alanı") {
                    Label("Deney Notları", systemImage: "note.text")
                    Label("Hesaplamalar", systemImage: "function")
                    Label("Analizler", systemImage: "chart.xyaxis.line")
                }

                Section("Laboratuvar") {
                    Label("Protokoller", systemImage: "list.clipboard")
                    Label("Stok Takibi", systemImage: "shippingbox")
                    Label("Cihazlar", systemImage: "sensor.tag.radiowaves.forward")
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("LabMate")
            .searchable(text: $searchText, prompt: "Ara")
        }
    }
}

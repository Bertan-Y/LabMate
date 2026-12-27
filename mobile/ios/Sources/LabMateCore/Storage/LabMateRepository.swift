import Foundation

public enum LabMateRepositoryError: Error, Sendable, Equatable {
    case projectNotFound(id: String)
    case itemNotFound(id: String)
    case entryUndeletable(id: String)
    case invalidIdentifier(String)
    case serializationFailed
}

/// Kalıcı JSON proje & bağımsız envanter deposu (Swift 6 `actor`).
///
/// - Projeler: `<baseDirectory>/projects/<projectId>.json` (atomik yazım + `DesktopBridge` + `mergeUnknownFields` + `stripMigratedInventory`)
/// - Envanter: `<baseDirectory>/envanter/lab/envanter.json` ve `<baseDirectory>/envanter/projeler/<pid>/envanter.json`
public actor LabMateRepository {
    public let baseDirectory: URL
    public let projectsDirectory: URL
    public let inventoryDirectory: URL

    private let decoder: JSONDecoder
    private let encoder: JSONEncoder

    public init(baseDirectory: URL? = nil) {
        let root: URL
        if let baseDirectory = baseDirectory {
            root = baseDirectory
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? FileManager.default.temporaryDirectory
            root = appSupport.appendingPathComponent("LabMate", isDirectory: true)
        }
        self.baseDirectory = root
        self.projectsDirectory = root.appendingPathComponent("projects", isDirectory: true)
        self.inventoryDirectory = root.appendingPathComponent("envanter", isDirectory: true)
        self.decoder = JSONDecoder()
        let enc = JSONEncoder()
        enc.outputFormatting = [.withoutEscapingSlashes, .sortedKeys]
        self.encoder = enc
    }

    // MARK: - Project Persistence

    public func loadProjects() throws -> [Project] {
        try ensureDirectories()
        let fm = FileManager.default
        let files = try fm.contentsOfDirectory(
            at: projectsDirectory,
            includingPropertiesForKeys: [.contentModificationDateKey],
            options: [.skipsHiddenFiles]
        ).filter { $0.pathExtension.lowercased() == "json" }

        var kayitlar: [ProjeSirala.Kayit] = []
        kayitlar.reserveCapacity(files.count)

        for fileURL in files {
            let resourceValues = try? fileURL.resourceValues(forKeys: [.contentModificationDateKey])
            let mtimeMs = Int64(((resourceValues?.contentModificationDate?.timeIntervalSince1970) ?? 0.0) * 1000.0)
            do {
                let project = try decodeProjectFile(at: fileURL)
                kayitlar.append(ProjeSirala.Kayit(proje: project, dosyaMtime: mtimeMs))
            } catch {
                let fallbackId = fileURL.deletingPathExtension().lastPathComponent
                let placeholder = Project(
                    id: fallbackId,
                    ad: fallbackId,
                    loadError: error.localizedDescription,
                    sourceFileName: fileURL.lastPathComponent
                )
                kayitlar.append(ProjeSirala.Kayit(proje: placeholder, dosyaMtime: mtimeMs))
            }
        }
        return ProjeSirala.sirala(kayitlar)
    }

    public func loadProject(id: String) throws -> Project? {
        try ensureDirectories()
        let url = try projectFileURL(for: id)
        guard FileManager.default.fileExists(atPath: url.path) else {
            return nil
        }
        return try decodeProjectFile(at: url)
    }

    public func saveProject(_ project: Project) throws {
        try ensureDirectories()
        var normalized = project.normalized()
        normalized.updatedAt = LabDefteriTarih.simdi()
        let encodedData = try encoder.encode(normalized)
        var serialized = try JSONValue.parseObject(from: encodedData)
        mergeUnknownFields(project: normalized, serialized: &serialized)
        stripMigratedInventory(project: normalized, serialized: &serialized)
        let finalData = try JSONValue.encodeObject(serialized, prettyPrinted: true)
        let targetURL = try projectFileURL(for: normalized.id)
        try writeAtomically(finalData, to: targetURL)
    }

    public func deleteProject(id: String) throws {
        let url = try projectFileURL(for: id)
        if FileManager.default.fileExists(atPath: url.path) {
            try FileManager.default.removeItem(at: url)
        }
        JsonExtras.forget(JsonExtras.PROJECT, id)
    }

    // MARK: - Todo CRUD

    @discardableResult
    public func addTodo(projectId: String, item: TodoItem) throws -> Project {
        var project = try requireProject(id: projectId)
        project.todoList.append(item)
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func updateTodo(projectId: String, item: TodoItem) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.todoList.firstIndex(where: { $0.id == item.id }) else {
            throw LabMateRepositoryError.itemNotFound(id: item.id)
        }
        project.todoList[idx] = item
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func deleteTodo(projectId: String, todoId: String) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.todoList.firstIndex(where: { $0.id == todoId }) else {
            throw LabMateRepositoryError.itemNotFound(id: todoId)
        }
        project.todoList.remove(at: idx)
        JsonExtras.forget(JsonExtras.TODO, todoId)
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func toggleTodo(projectId: String, todoId: String, completedBy: String = "") throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.todoList.firstIndex(where: { $0.id == todoId }) else {
            throw LabMateRepositoryError.itemNotFound(id: todoId)
        }
        let nextDone = !project.todoList[idx].done
        project.todoList[idx].done = nextDone
        project.todoList[idx].taskStatus = nextDone ? "DONE" : "PLANNED"
        project.todoList[idx].completedBy = nextDone ? completedBy : ""
        try saveProject(project)
        return project.normalized()
    }

    // MARK: - LabDefteri (NotebookEntry) CRUD

    @discardableResult
    public func addNotebookEntry(projectId: String, entry: NotebookEntry) throws -> Project {
        var project = try requireProject(id: projectId)
        project.labNotebook.append(entry)
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func updateNotebookEntry(projectId: String, entry: NotebookEntry) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.labNotebook.firstIndex(where: { $0.id == entry.id }) else {
            throw LabMateRepositoryError.itemNotFound(id: entry.id)
        }
        project.labNotebook[idx] = entry
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func deleteNotebookEntry(projectId: String, entryId: String) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.labNotebook.firstIndex(where: { $0.id == entryId }) else {
            throw LabMateRepositoryError.itemNotFound(id: entryId)
        }
        if project.labNotebook[idx].isUndeletable {
            throw LabMateRepositoryError.entryUndeletable(id: entryId)
        }
        project.labNotebook.remove(at: idx)
        JsonExtras.forget(JsonExtras.NOTE, entryId)
        try saveProject(project)
        return project.normalized()
    }

    // MARK: - Procedure CRUD

    @discardableResult
    public func addProcedure(projectId: String, procedure: Procedure) throws -> Project {
        var project = try requireProject(id: projectId)
        project.procedures.append(procedure)
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func updateProcedure(projectId: String, procedure: Procedure) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.procedures.firstIndex(where: { $0.id == procedure.id }) else {
            throw LabMateRepositoryError.itemNotFound(id: procedure.id)
        }
        project.procedures[idx] = procedure
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func deleteProcedure(projectId: String, procedureId: String) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.procedures.firstIndex(where: { $0.id == procedureId }) else {
            throw LabMateRepositoryError.itemNotFound(id: procedureId)
        }
        project.procedures.remove(at: idx)
        JsonExtras.forget(JsonExtras.PROCEDURE, procedureId)
        try saveProject(project)
        return project.normalized()
    }

    // MARK: - Experiment CRUD

    @discardableResult
    public func addExperiment(projectId: String, experiment: Experiment) throws -> Project {
        var project = try requireProject(id: projectId)
        project.experiments.append(experiment)
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func updateExperiment(projectId: String, experiment: Experiment) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.experiments.firstIndex(where: { $0.id == experiment.id }) else {
            throw LabMateRepositoryError.itemNotFound(id: experiment.id)
        }
        project.experiments[idx] = experiment
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func deleteExperiment(projectId: String, experimentId: String) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.experiments.firstIndex(where: { $0.id == experimentId }) else {
            throw LabMateRepositoryError.itemNotFound(id: experimentId)
        }
        project.experiments.remove(at: idx)
        JsonExtras.forget(JsonExtras.EXPERIMENT, experimentId)
        try saveProject(project)
        return project.normalized()
    }

    // MARK: - SampleMaster CRUD

    @discardableResult
    public func addSample(projectId: String, sample: SampleMaster) throws -> Project {
        var project = try requireProject(id: projectId)
        project.samples.append(sample)
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func updateSample(projectId: String, sample: SampleMaster) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.samples.firstIndex(where: { $0.id == sample.id }) else {
            throw LabMateRepositoryError.itemNotFound(id: sample.id)
        }
        project.samples[idx] = sample
        try saveProject(project)
        return project.normalized()
    }

    @discardableResult
    public func deleteSample(projectId: String, sampleId: String) throws -> Project {
        var project = try requireProject(id: projectId)
        guard let idx = project.samples.firstIndex(where: { $0.id == sampleId }) else {
            throw LabMateRepositoryError.itemNotFound(id: sampleId)
        }
        project.samples.remove(at: idx)
        JsonExtras.forget(JsonExtras.SAMPLE, sampleId)
        try saveProject(project)
        return project.normalized()
    }

    // MARK: - Standalone Inventory Store (EnvanterKayit)

    public func loadInventory(scope: String = EnvanterKayit.kapsamLab, projectId: String? = nil) throws -> [EnvanterKayit] {
        try ensureDirectories()
        let url = try inventoryFileURL(scope: scope, projectId: projectId)
        return try readInventoryFile(at: url).filter { $0.silindi == nil }
    }

    public func loadAllInventory() throws -> [EnvanterKayit] {
        try ensureDirectories()
        var byId: [String: EnvanterKayit] = [:]
        let labURL = inventoryDirectory
            .appendingPathComponent(EnvanterKayit.kapsamLab, isDirectory: true)
            .appendingPathComponent("envanter.json")
        for rec in try readInventoryFile(at: labURL) where rec.silindi == nil {
            byId[rec.eid] = rec
        }
        let projelerDir = inventoryDirectory.appendingPathComponent("projeler", isDirectory: true)
        if FileManager.default.fileExists(atPath: projelerDir.path) {
            let subdirs = try FileManager.default.contentsOfDirectory(
                at: projelerDir,
                includingPropertiesForKeys: nil,
                options: [.skipsHiddenFiles]
            )
            for dir in subdirs {
                let f = dir.appendingPathComponent("envanter.json")
                for rec in try readInventoryFile(at: f) where rec.silindi == nil {
                    byId[rec.eid] = rec
                }
            }
        }
        return byId.values.sorted { $0.ad.localizedCaseInsensitiveCompare($1.ad) == .orderedAscending }
    }

    public func saveInventoryRecord(_ record: EnvanterKayit, projectId: String? = nil) throws {
        try ensureDirectories()
        let resolvedProjectId = projectId ?? record.projeIds.first
        let url = try inventoryFileURL(scope: record.kapsam, projectId: resolvedProjectId)
        var records = try readInventoryFile(at: url)
        if let idx = records.firstIndex(where: { $0.eid == record.eid }) {
            records[idx] = record
        } else {
            records.append(record)
        }
        try writeInventoryFile(records, to: url)
    }

    public func deleteInventoryRecord(
        eid: String,
        scope: String = EnvanterKayit.kapsamLab,
        projectId: String? = nil
    ) throws {
        try ensureDirectories()
        let url = try inventoryFileURL(scope: scope, projectId: projectId)
        var records = try readInventoryFile(at: url)
        records.removeAll { $0.eid == eid }
        try writeInventoryFile(records, to: url)
    }

    // MARK: - Private Helpers

    private func requireProject(id: String) throws -> Project {
        guard let project = try loadProject(id: id) else {
            throw LabMateRepositoryError.projectNotFound(id: id)
        }
        return project
    }

    private func decodeProjectFile(at url: URL) throws -> Project {
        let data = try Data(contentsOf: url)
        var root = try JSONValue.parseObject(from: data)
        DesktopBridge.preParseNormalize(&root)
        let normalizedData = try JSONValue.encodeObject(root, prettyPrinted: false)
        var project = try decoder.decode(Project.self, from: normalizedData)
        project.normalize()
        captureUnknownFields(project: project, root: root)
        project.sourceFileName = url.lastPathComponent
        return project
    }

    private func ensureDirectories() throws {
        let fm = FileManager.default
        for dir in [baseDirectory, projectsDirectory, inventoryDirectory] {
            if !fm.fileExists(atPath: dir.path) {
                try fm.createDirectory(at: dir, withIntermediateDirectories: true)
            }
        }
    }

    private func projectFileURL(for id: String) throws -> URL {
        let safe = try validatePathSegment(id)
        return projectsDirectory.appendingPathComponent("\(safe).json")
    }

    private func inventoryFileURL(scope: String, projectId: String?) throws -> URL {
        if scope == EnvanterKayit.kapsamLab {
            let dir = inventoryDirectory.appendingPathComponent(EnvanterKayit.kapsamLab, isDirectory: true)
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            return dir.appendingPathComponent("envanter.json")
        }
        guard let pid = projectId, !pid.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw LabMateRepositoryError.invalidIdentifier("projectId")
        }
        let safePid = try validatePathSegment(pid)
        let dir = inventoryDirectory
            .appendingPathComponent("projeler", isDirectory: true)
            .appendingPathComponent(safePid, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("envanter.json")
    }

    private func validatePathSegment(_ raw: String) throws -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              !trimmed.contains("/"),
              !trimmed.contains("\\"),
              !trimmed.contains(".."),
              !trimmed.contains("\0") else {
            throw LabMateRepositoryError.invalidIdentifier(raw)
        }
        return trimmed
    }

    private func readInventoryFile(at url: URL) throws -> [EnvanterKayit] {
        guard FileManager.default.fileExists(atPath: url.path) else {
            return []
        }
        let data = try Data(contentsOf: url)
        let root = try JSONValue.parseObject(from: data)
        guard let arr = root["kayitlar"]?.arrayValue else { return [] }
        return arr.compactMap { el -> EnvanterKayit? in
            guard case .object(let dict) = el else { return nil }
            return EnvanterKayit.from(dict)
        }
    }

    private func writeInventoryFile(_ records: [EnvanterKayit], to url: URL) throws {
        let payload: [String: JSONValue] = [
            "kayitlar": .array(records.map { .object($0.toJSONObject()) })
        ]
        let data = try JSONValue.encodeObject(payload, prettyPrinted: true)
        try writeAtomically(data, to: url)
    }

    private func writeAtomically(_ data: Data, to targetURL: URL) throws {
        let fm = FileManager.default
        let dir = targetURL.deletingLastPathComponent()
        if !fm.fileExists(atPath: dir.path) {
            try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        let tmpURL = dir.appendingPathComponent(".\(targetURL.lastPathComponent).\(UUID().uuidString).tmp")
        try data.write(to: tmpURL, options: [.atomic])
        if fm.fileExists(atPath: targetURL.path) {
            _ = try fm.replaceItemAt(targetURL, withItemAt: tmpURL)
        } else {
            try fm.moveItem(at: tmpURL, to: targetURL)
        }
    }
}

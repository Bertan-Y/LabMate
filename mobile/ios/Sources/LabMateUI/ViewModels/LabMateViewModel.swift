import Observation
import LabMateCore

@MainActor
@Observable
public final class LabMateViewModel {
    public var projects: [Project] = []
    public var selectedProjectId: String?
    public var selectedProject: Project? {
        projects.first { $0.id == selectedProjectId }
    }
    public var searchQuery: String = ""
    public var inventoryRecords: [EnvanterKayit] = []
    public var isLoading: Bool = false
    public var isSyncing: Bool = false
    public var errorMessage: String?
    public var statusMessage: String?
    public var driveConnected: Bool = false

    private let repository: LabMateRepository
    private let auditTrail: AuditTrailStore
    private let driveAuth: DriveAuthManager?
    private let driveSync: DriveProjectSync?

    public var auditTrailStore: AuditTrailStore { auditTrail }

    public init(
        repository: LabMateRepository,
        auditTrail: AuditTrailStore,
        driveAuth: DriveAuthManager? = nil,
        driveSync: DriveProjectSync? = nil
    ) {
        self.repository = repository
        self.auditTrail = auditTrail
        self.driveAuth = driveAuth
        self.driveSync = driveSync
    }

    // MARK: - Yükleme

    public func loadAll() async {
        isLoading = true
        defer { isLoading = false }

        let projectsOrNil = try? await repository.loadProjects()
        if projectsOrNil == nil {
            self.errorMessage = "Projeler yüklenemedi"
        }
        let projects = projectsOrNil ?? []
        self.projects = projects

        let inventoryOrNil = try? await repository.loadAllInventory()
        if inventoryOrNil == nil {
            self.errorMessage = "Envanter kayıtları yüklenemedi"
        }
        self.inventoryRecords = inventoryOrNil ?? []

        if let id = selectedProjectId, !projects.contains(where: { $0.id == id }) {
            self.selectedProjectId = nil
        }

        self.statusMessage = "Veriler yüklendi"
    }

    // MARK: - Proje CRUD

    public func createProject(name: String) async {
        let project = Project(ad: name)
        do {
            try await repository.saveProject(project)
        } catch {
            self.errorMessage = "Proje oluşturulamadı: \(error)"
            return
        }
        await self.audit("PROJE_OLUSTURMA", targetId: project.id, details: "Proje oluşturuldu: \(name)")
        await self.loadAll()
        self.statusMessage = "Proje oluşturuldu: \(name)"
    }

    public func deleteProject(_ projectId: String) async {
        do {
            try await repository.deleteProject(id: projectId)
        } catch {
            self.errorMessage = "Proje silinemedi: \(error)"
            return
        }
        self.projects.removeAll { $0.id == projectId }
        if self.selectedProjectId == projectId {
            self.selectedProjectId = nil
        }
        await self.audit("PROJE_SILME", targetId: projectId, details: "Proje silindi: \(projectId)")
        await self.loadAll()
        self.statusMessage = "Proje silindi: \(projectId)"
    }

    // MARK: - Todo CRUD

    public func addTodo(projectId: String, item: TodoItem) async {
        do {
            _ = try await repository.addTodo(projectId: projectId, item: item)
        } catch {
            self.errorMessage = "Todo eklenemedi: \(error)"
            return
        }
        await self.audit("TODO_EKLEME", targetId: item.id, details: "Todo eklendi: \(item.task)")
        await self.loadAll()
        self.statusMessage = "Todo eklendi: \(item.task)"
    }

    public func toggleTodo(projectId: String, todoId: String, completedBy: String = "") async {
        do {
            _ = try await repository.toggleTodo(projectId: projectId, todoId: todoId, completedBy: completedBy)
        } catch {
            self.errorMessage = "Todo güncellenemedi: \(error)"
            return
        }
        await self.audit("TODO_TOGGLE", targetId: todoId, details: "Todo değiştirildi: \(todoId)")
        await self.loadAll()
        self.statusMessage = "Todo güncellendi: \(todoId)"
    }

    public func updateTodo(projectId: String, item: TodoItem) async {
        do {
            _ = try await repository.updateTodo(projectId: projectId, item: item)
        } catch {
            self.errorMessage = "Todo güncellenemedi: \(error)"
            return
        }
        await self.audit("TODO_GUNCELLEME", targetId: item.id, details: "Todo güncellendi: \(item.task)")
        await self.loadAll()
        self.statusMessage = "Todo güncellendi: \(item.task)"
    }

    public func deleteTodo(projectId: String, todoId: String) async {
        do {
            _ = try await repository.deleteTodo(projectId: projectId, todoId: todoId)
        } catch {
            self.errorMessage = "Todo silinemedi: \(error)"
            return
        }
        await self.audit("TODO_SONSUZ", targetId: todoId, details: "Todo silindi: \(todoId)")
        await self.loadAll()
        self.statusMessage = "Todo silindi: \(todoId)"
    }

    // MARK: - LabDefteri (NotebookEntry) CRUD

    public func addNotebookEntry(projectId: String, entry: NotebookEntry) async {
        do {
            _ = try await repository.addNotebookEntry(projectId: projectId, entry: entry)
        } catch {
            self.errorMessage = "Not eklenemedi: \(error)"
            return
        }
        await self.audit("NOT_EKLEME", targetId: entry.id, details: "Not eklendi: \(entry.note)")
        await self.loadAll()
        self.statusMessage = "Not eklendi: \(entry.note)"
    }

    public func updateNotebookEntry(projectId: String, entry: NotebookEntry) async {
        do {
            _ = try await repository.updateNotebookEntry(projectId: projectId, entry: entry)
        } catch {
            self.errorMessage = "Not güncellenemedi: \(error)"
            return
        }
        await self.audit("NOT_GUNCELLEME", targetId: entry.id, details: "Not güncellendi: \(entry.note)")
        await self.loadAll()
        self.statusMessage = "Not güncellendi: \(entry.note)"
    }

    public func deleteNotebookEntry(projectId: String, entryId: String) async {
        do {
            _ = try await repository.deleteNotebookEntry(projectId: projectId, entryId: entryId)
        } catch {
            self.errorMessage = "Not silinemedi: \(error)"
            return
        }
        await self.audit("NOT_SILME", targetId: entryId, details: "Not silindi: \(entryId)")
        await self.loadAll()
        self.statusMessage = "Not silindi: \(entryId)"
    }

    // MARK: - Prosedür CRUD

    public func addProcedure(projectId: String, procedure: Procedure) async {
        do {
            _ = try await repository.addProcedure(projectId: projectId, procedure: procedure)
        } catch {
            self.errorMessage = "Prosedür eklenemedi: \(error)"
            return
        }
        await self.audit("PROCEDUR_EKLEME", targetId: procedure.id, details: "Prosedür eklendi: \(procedure.ad)")
        await self.loadAll()
        self.statusMessage = "Prosedür eklendi: \(procedure.ad)"
    }

    public func updateProcedure(projectId: String, procedure: Procedure) async {
        do {
            _ = try await repository.updateProcedure(projectId: projectId, procedure: procedure)
        } catch {
            self.errorMessage = "Prosedür güncellenemedi: \(error)"
            return
        }
        await self.audit("PROCEDUR_GUNCELLEME", targetId: procedure.id, details: "Prosedür güncellendi: \(procedure.ad)")
        await self.loadAll()
        self.statusMessage = "Prosedür güncellendi: \(procedure.ad)"
    }

    public func deleteProcedure(projectId: String, procedureId: String) async {
        do {
            _ = try await repository.deleteProcedure(projectId: projectId, procedureId: procedureId)
        } catch {
            self.errorMessage = "Prosedür silinemedi: \(error)"
            return
        }
        await self.audit("PROCEDUR_SILME", targetId: procedureId, details: "Prosedür silindi: \(procedureId)")
        await self.loadAll()
        self.statusMessage = "Prosedür silindi: \(procedureId)"
    }

    // MARK: - Deney CRUD

    public func addExperiment(projectId: String, experiment: Experiment) async {
        do {
            _ = try await repository.addExperiment(projectId: projectId, experiment: experiment)
        } catch {
            self.errorMessage = "Deney eklenemedi: \(error)"
            return
        }
        await self.audit("DENEY_EKLEME", targetId: experiment.id, details: "Deney eklendi: \(experiment.ad)")
        await self.loadAll()
        self.statusMessage = "Deney eklendi: \(experiment.ad)"
    }

    public func updateExperiment(projectId: String, experiment: Experiment) async {
        do {
            _ = try await repository.updateExperiment(projectId: projectId, experiment: experiment)
        } catch {
            self.errorMessage = "Deney güncellenemedi: \(error)"
            return
        }
        await self.audit("DENEY_GUNCELLEME", targetId: experiment.id, details: "Deney güncellendi: \(experiment.ad)")
        await self.loadAll()
        self.statusMessage = "Deney güncellendi: \(experiment.ad)"
    }

    public func makeExperimentViewModel() -> ExperimentViewModel {
        ExperimentViewModel(repository: repository, auditTrail: auditTrail)
    }

    public func deleteExperiment(projectId: String, experimentId: String) async {
        do {
            _ = try await repository.deleteExperiment(projectId: projectId, experimentId: experimentId)
        } catch {
            self.errorMessage = "Deney silinemedi: \(error)"
            return
        }
        await self.audit("DENEY_SILME", targetId: experimentId, details: "Deney silindi: \(experimentId)")
        await self.loadAll()
        self.statusMessage = "Deney silindi: \(experimentId)"
    }

    // MARK: - Ornek (SampleMaster) CRUD

    public func addSample(projectId: String, sample: SampleMaster) async {
        do {
            _ = try await repository.addSample(projectId: projectId, sample: sample)
        } catch {
            self.errorMessage = "Ornek eklenemedi: \(error)"
            return
        }
        await self.audit("ORNEK_EKLEME", targetId: sample.id, details: "Ornek eklendi: \(sample.description)")
        await self.loadAll()
        self.statusMessage = "Ornek eklendi: \(sample.description)"
    }

    public func deleteSample(projectId: String, sampleId: String) async {
        do {
            _ = try await repository.deleteSample(projectId: projectId, sampleId: sampleId)
        } catch {
            self.errorMessage = "Ornek silinemedi: \(error)"
            return
        }
        await self.audit("ORNEK_SILME", targetId: sampleId, details: "Ornek silindi: \(sampleId)")
        await self.loadAll()
        self.statusMessage = "Ornek silindi: \(sampleId)"
    }

    // MARK: - Envanter CRUD

    public func addInventory(_ record: EnvanterKayit) async {
        do {
            try await repository.saveInventoryRecord(record)
        } catch {
            self.errorMessage = "Envanter kaydı kaydedilemedi: \(error)"
            return
        }
        await self.audit("ENVANTER_EKLEME", targetId: record.eid, details: "Envanter kaydı eklendi: \(record.ad)")
        let inventoryOrNil = try? await repository.loadAllInventory()
        if let inventory = inventoryOrNil {
            self.inventoryRecords = inventory
        }
        self.statusMessage = "Envanter kaydı eklendi: \(record.ad)"
    }

    public func deleteInventory(eid: String) async {
        do {
            try await repository.deleteInventoryRecord(eid: eid)
        } catch {
            self.errorMessage = "Envanter kaydı silinemedi: \(error)"
            return
        }
        await self.audit("ENVANTER_SILME", targetId: eid, details: "Envanter kaydı silindi: \(eid)")
        let inventoryOrNil = try? await repository.loadAllInventory()
        if let inventory = inventoryOrNil {
            self.inventoryRecords = inventory
        }
        self.statusMessage = "Envanter kaydı silindi: \(eid)"
    }

    // MARK: - Drive

    public func triggerDriveSync() async {
        guard let driveSync = driveSync else {
            self.statusMessage = "Drive senkronu yok"
            return
        }
        self.isSyncing = true
        defer { self.isSyncing = false }

        let result = await driveSync.sync()

        var connected = false
        if let auth = driveAuth {
            connected = await auth.isAuthorized()
        }
        self.driveConnected = connected

        await self.loadAll()

        self.statusMessage = "Senkron tamam: \(result.cekilen) silindi, \(result.yuklenen) yuklendi, \(result.atlanan) atlandi"
    }

    // MARK: - Private Helpers

    private func audit(_ action: String, targetId: String?, details: String) async {
        do {
            _ = try await auditTrail.append(
                actor: "LabMateViewModel",
                action: action,
                targetId: targetId,
                details: details
            )
        } catch {
            self.errorMessage = "Denetim kaydı eklenemedi: \(error)"
        }
    }
}

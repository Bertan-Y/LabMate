import Foundation
import Observation

import LabMateCore

// MARK: - Deney akış durumu
// Core `ExperimentStatus` PAUSED case'ini içermediği için
// UI akışında görünen durumlardan tanımlar.

public enum ExperimentFlowStatus: String {
    case active = "ACTIVE"
    case paused = "PAUSED"
    case finished = "FINISHED"
    case cancelled = "CANCELLED"
}

// MARK: - ExperimentViewModel

@MainActor
@Observable
public final class ExperimentViewModel {
    // MARK: - State

    public var experiments: [Experiment] = []
    public var selectedExperimentId: String?
    public var selectedExperiment: Experiment? {
        guard let id = selectedExperimentId else { return nil }
        return experiments.first(where: { $0.id == id })
    }
    public var currentStepIndex: Int = 0
    public var steps: [DeneyAdimi] = []
    public var deviations: [ProtokolSapmasi] = []
    public var isLoading: Bool = false
    public var errorMessage: String?
    public var statusMessage: String?

    // MARK: - Dependencies

    private let repository: LabMateRepository
    private let auditTrail: AuditTrailStore?

    // MARK: - Private state

    private var projects: [Project] = []
    private var flowStatusByExperimentId: [String: ExperimentFlowStatus] = [:]

    // MARK: - Init

    public init(repository: LabMateRepository, auditTrail: AuditTrailStore? = nil) {
        self.repository = repository
        self.auditTrail = auditTrail
    }

    // MARK: - Yükleme ve deney seçimi

    public func loadAll() async {
        isLoading = true
        defer { isLoading = false }

        let loadedProjects = (try? await repository.loadProjects()) ?? []
        projects = loadedProjects
        experiments = projects.flatMap { $0.experiments }
        registerFlowStatuses()
        if let id = selectedExperimentId {
            await refreshSelectedExperiment()
        }
    }

    public func selectExperiment(_ experimentId: String) async {
        selectedExperimentId = experimentId
        statusMessage = "Deney seçildi"
        currentStepIndex = 0
        if let experiment = await fetchExperiment(id: experimentId) {
            if !experiments.contains(where: { $0.id == experiment.id }) {
                experiments.append(experiment)
            }
            let project = await projectContainingExperiment(experiment.id)
            steps = stepsForExperiment(experiment, project: project)
            deviations = experiment.sapmalar
            registerFlowStatuses()
            statusMessage = "Deney yüklendi: \(experiment.ad)"
        } else {
            steps = []
            deviations = []
            statusMessage = "Deney bulunamadı: \(experimentId)"
        }
    }

    public func refreshSelectedExperiment() async {
        guard let id = selectedExperimentId else { return }
        if let experiment = await fetchExperiment(id: id) {
            if !experiments.contains(where: { $0.id == experiment.id }) {
                experiments.append(experiment)
            }
            let project = await projectContainingExperiment(id)
            steps = stepsForExperiment(experiment, project: project)
            deviations = experiment.sapmalar
            registerFlowStatuses()
        } else {
            steps = []
            deviations = []
        }
    }

    // MARK: - Durum geçişleri

    /// Seçili (veya verilen) deneyin akış durumunu döner.
    /// `ExperimentFlowStatus` kaydedilmiş durumu bir önce kontrol eder;
    /// yoksa `Experiment.durum` (core enum) üzerinden türetilir.
    public func currentStatus(for experimentId: String?) -> ExperimentFlowStatus {
        if let id = experimentId {
            if let status = flowStatusByExperimentId[id] {
                return status
            }
            if let experiment = experiments.first(where: { $0.id == id }) {
                return flowStatus(for: experiment.durum)
            }
        }
        return .active
    }

    public func setStatus(_ status: ExperimentFlowStatus) async {
        guard let experimentId = selectedExperimentId else {
            errorMessage = "Önce bir deney seçilmelidir."
            return
        }
        let current = currentStatus(for: experimentId)
        let allowed: Set<ExperimentFlowStatus>
        switch current {
        case .active:
            allowed = [.paused, .finished, .cancelled]
        case .paused:
            allowed = [.active, .finished, .cancelled]
        case .finished, .cancelled:
            allowed = []
        }
        guard allowed.contains(status) else {
            errorMessage = "Geçersiz durum değişimi: mevcut \(current.rawValue), hedef \(status.rawValue)"
            return
        }
        guard var experiment = experiments.first(where: { $0.id == experimentId }) else {
            errorMessage = "Deney bulunamadı: \(experimentId)"
            return
        }
        // Core enum PAUSED içermediği için .paused hedefi .active'a map edilir.
        experiment.durum = experimentDurum(for: status)
        flowStatusByExperimentId[experimentId] = status
        if let index = experiments.firstIndex(where: { $0.id == experimentId }) {
            experiments[index] = experiment
        }
        _ = await persistExperiment(experiment)
        statusMessage = "Durum güncellendi: \(status.rawValue)"
        await appendAudit(action: "setStatus", targetId: experimentId, details: "durum=\(status.rawValue)")
    }

    // MARK: - Adım takibi

    public func addStep(metin: String, kaynak: String = "", setupFileId: String = "", petriId: String = "") async {
        let step = DeneyAdimi(metin: metin, kaynak: kaynak, setupFileId: setupFileId, petriId: petriId)
        steps.append(step)

        if let experimentId = selectedExperimentId {
            if var experiment = experiments.first(where: { $0.id == experimentId }) {
                if !experiment.adimlar.contains(where: { $0.id == step.id }) {
                    experiment.adimlar.append(step)
                }
                if let index = experiments.firstIndex(where: { $0.id == experimentId }) {
                    experiments[index] = experiment
                }
                _ = await persistExperiment(experiment)
            }
        }

        statusMessage = "Adım eklendi: \(metin)"
        await appendAudit(action: "addStep", targetId: selectedExperimentId, details: "adim=\(step.id)")
    }

    public func addStep(text: String, kaynak: String? = nil) async {
        await addStep(metin: text, kaynak: kaynak ?? "", setupFileId: "", petriId: "")
    }

    public func advanceToNextStep() async {
        if currentStepIndex < steps.count - 1 {
            currentStepIndex += 1
        }
        if let experimentId = selectedExperimentId {
            if var experiment = experiments.first(where: { $0.id == experimentId }) {
                if !steps.isEmpty {
                    experiment.adimlar = steps
                }
                if let index = experiments.firstIndex(where: { $0.id == experimentId }) {
                    experiments[index] = experiment
                }
                _ = await persistExperiment(experiment)
            }
        }
    }

    // MARK: - Sapma ekleme / silme

    public func addDeviation(experimentId: String, sapma: ProtokolSapmasi) async {
        var experiment = experiments.first(where: { $0.id == experimentId })
        if experiment == nil {
            experiment = await fetchExperiment(id: experimentId)
        }
        guard var exp = experiment else {
            errorMessage = "Deney bulunamadı: \(experimentId)"
            return
        }
        if !exp.sapmalar.contains(where: { $0.id == sapma.id }) {
            exp.sapmalar.append(sapma)
        }
        if let index = experiments.firstIndex(where: { $0.id == experimentId }) {
            experiments[index] = exp
        }
        _ = await persistExperiment(exp)
        if selectedExperiment?.id == experimentId {
            deviations = exp.sapmalar
        }
        statusMessage = "Sapma eklendi"
        await appendAudit(action: "addDeviation", targetId: experimentId, details: "sapma=\(sapma.id)")
    }

    public func deleteDeviation(experimentId: String, sapmaId: String) async {
        var experiment = experiments.first(where: { $0.id == experimentId })
        if experiment == nil {
            experiment = await fetchExperiment(id: experimentId)
        }
        guard var exp = experiment else {
            errorMessage = "Deney bulunamadı: \(experimentId)"
            return
        }
        exp.sapmalar.removeAll { $0.id == sapmaId }
        if let index = experiments.firstIndex(where: { $0.id == experimentId }) {
            experiments[index] = exp
        }
        _ = await persistExperiment(exp)
        if selectedExperiment?.id == experimentId {
            deviations = exp.sapmalar
        }
        statusMessage = "Sapma silindi: \(sapmaId)"
        await appendAudit(action: "deleteDeviation", targetId: experimentId, details: "sapma=\(sapmaId)")
    }

    // MARK: - Örnek / prosedür bağlama

    public func addSampleToExperiment(experimentId: String, sampleId: String) async {
        var experiment = experiments.first(where: { $0.id == experimentId })
        if experiment == nil {
            experiment = await fetchExperiment(id: experimentId)
        }
        guard var exp = experiment else {
            errorMessage = "Deney bulunamadı: \(experimentId)"
            return
        }
        if !exp.sampleIds.contains(where: { $0 == sampleId }) {
            exp.sampleIds.append(sampleId)
        }
        if let index = experiments.firstIndex(where: { $0.id == experimentId }) {
            experiments[index] = exp
        }
        _ = await persistExperiment(exp)
        statusMessage = "Örnek bağlandı: \(sampleId)"
        await appendAudit(action: "addSampleToExperiment", targetId: experimentId, details: "sample=\(sampleId)")
    }

    public func addProcedureToExperiment(experimentId: String, procedureId: String) async {
        var experiment = experiments.first(where: { $0.id == experimentId })
        if experiment == nil {
            experiment = await fetchExperiment(id: experimentId)
        }
        guard var exp = experiment else {
            errorMessage = "Deney bulunamadı: \(experimentId)"
            return
        }
        if !exp.procedureIds.contains(where: { $0 == procedureId }) {
            exp.procedureIds.append(procedureId)
        }
        if let index = experiments.firstIndex(where: { $0.id == experimentId }) {
            experiments[index] = exp
        }
        _ = await persistExperiment(exp)
        statusMessage = "Prosedür bağlandı: \(procedureId)"
        await appendAudit(action: "addProcedureToExperiment", targetId: experimentId, details: "procedure=\(procedureId)")
    }

    // MARK: - Private helpers

    private func fetchExperiment(id: String) async -> Experiment? {
        if let experiment = experiments.first(where: { $0.id == id }) {
            return experiment
        }
        let loadedProjects = (try? await repository.loadProjects()) ?? []
        for project in loadedProjects where !projects.contains(where: { $0.id == project.id }) {
            projects.append(project)
        }
        return loadedProjects.flatMap { $0.experiments }.first(where: { $0.id == id })
    }

    private func projectContainingExperiment(_ experimentId: String) async -> Project? {
        if let project = findProjectContainingExperiment(experimentId) {
            return project
        }
        let loadedProjects = (try? await repository.loadProjects()) ?? []
        for project in loadedProjects where !projects.contains(where: { $0.id == project.id }) {
            projects.append(project)
        }
        if let project = loadedProjects.first(where: { $0.experiments.contains(where: { $0.id == experimentId }) }) {
            return project
        }
        return nil
    }

    private func findProjectContainingExperiment(_ experimentId: String) -> Project? {
        for project in projects {
            if project.experiments.contains(where: { $0.id == experimentId }) {
                return project
            }
        }
        return nil
    }

    /// Deneyin adımlarını üretir: önce deneyin `adimlar`, yoksa
    /// bağlı prosedürlerin `protocolSteps` eşleşmesiyle.
    private func stepsForExperiment(_ experiment: Experiment, project: Project?) -> [DeneyAdimi] {
        if !experiment.adimlar.isEmpty {
            return experiment.adimlar
        }
        guard let project = project else { return [] }
        var result: [DeneyAdimi] = []
        for procedureId in experiment.procedureIds {
            guard let procedure = project.procedures.first(where: { $0.id == procedureId }) else { continue }
            result.append(contentsOf: deneyAdimlar(from: procedure.protocolSteps))
        }
        return result
    }

    private func deneyAdimlar(from procedureSteps: [ProcedureStep]) -> [DeneyAdimi] {
        procedureSteps.map { step in
            DeneyAdimi(
                metin: step.description.isEmpty ? step.action : step.description,
                kaynak: step.action.isEmpty ? step.type : step.action,
                setupFileId: step.substanceName ?? "",
                petriId: ""
            )
        }
    }

    private func registerFlowStatuses() {
        for experiment in experiments {
            if flowStatusByExperimentId[experiment.id] == nil {
                flowStatusByExperimentId[experiment.id] = flowStatus(for: experiment.durum)
            }
        }
    }

    private func flowStatus(for status: ExperimentStatus) -> ExperimentFlowStatus {
        switch status {
        case .active: return .active
        case .finished: return .finished
        case .cancelled: return .cancelled
        }
    }

    private func experimentDurum(for status: ExperimentFlowStatus) -> ExperimentStatus {
        switch status {
        case .active, .paused: return .active
        case .finished: return .finished
        case .cancelled: return .cancelled
        }
    }

    @discardableResult
    private func persistExperiment(_ experiment: Experiment) async -> Bool {
        if let project = findProjectContainingExperiment(experiment.id) {
            return await persistExperimentIn(project: project, experiment: experiment)
        }
        let loadedProjects = (try? await repository.loadProjects()) ?? []
        if let project = loadedProjects.first(where: { $0.experiments.contains(where: { $0.id == experiment.id }) }) {
            return await persistExperimentIn(project: project, experiment: experiment)
        }
        return false
    }

    private func persistExperimentIn(project: Project, experiment: Experiment) async -> Bool {
        guard let updated = try? await repository.updateExperiment(projectId: project.id, experiment: experiment) else {
            return false
        }
        if let index = projects.firstIndex(where: { $0.id == project.id }) {
            projects[index] = updated
        }
        return true
    }

    private func appendAudit(action: String, targetId: String?, details: String) async {
        guard let store = auditTrail else { return }
        _ = try? await store.append(actor: "ExperimentViewModel", action: action, targetId: targetId, details: details)
    }
}

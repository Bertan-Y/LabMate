package com.labmate.app.assistant

import com.labmate.app.data.LabMateRepository
import com.labmate.app.data.Procedure

class ProcedureReader(
    private val repository: LabMateRepository
    // private val tts: TextToSpeechManager // Eğer bu sınıfınız henüz yoksa yoruma aldım, varsa constructora ekleyebilirsiniz.
) {
    private var currentProcedure: Procedure? = null
    private var currentStepIndex: Int = 0
    private var currentProjectId: String? = null
    private var currentStepsList: List<String> = emptyList()

    // Prosedürü başlat
    suspend fun startProcedure(
        projectId: String,
        procedureName: String?
    ): ReaderResult {
        currentProjectId = projectId
        val project = repository.getProjectById(projectId)
            ?: return ReaderResult.Error("Proje bulunamadı")

        val procedure = if (procedureName != null) {
            project.procedures.find {
                it.ad.lowercase().contains(procedureName.lowercase())
            }
        } else {
            project.procedures.firstOrNull()
        } ?: return ReaderResult.Error(
            if (procedureName != null)
                "'$procedureName' adlı prosedür bulunamadı. " +
                "Mevcut prosedürler: ${project.procedures.joinToString(", ") { it.ad }}"
            else "Bu projede prosedür bulunmuyor"
        )

        currentProcedure = procedure
        currentStepIndex = 0
        currentStepsList = procedure.adimlar.split("\n").filter { it.isNotBlank() }

        // Giriş konuşması
        val intro = buildString {
            append("${procedure.ad} prosedürü başlatılıyor. ")
            if (procedure.malzemeler.isNotEmpty()) {
                append("Önce malzemeleri kontrol edelim: ")
                val malzemelerList = procedure.malzemeler.map { "${it.miktar} ${it.birim} ${it.isim}" }
                append(malzemelerList.joinToString(", "))
                append(". Toplam ${currentStepsList.size} adım var. ")
            }
            append("Hazır olduğunuzda 'başla' veya 'sonraki adım' deyin.")
        }

        return ReaderResult.Success(
            text = intro,
            action = ReaderAction.WaitForConfirmation
        )
    }

    // Malzemeleri oku
    fun readMaterials(): ReaderResult {
        val proc = currentProcedure
            ?: return ReaderResult.Error("Aktif prosedür yok")
            
        val malzemelerList = proc.malzemeler.map { "${it.miktar} ${it.birim} ${it.isim}" }
        val text = "Gerekli malzemeler: " +
            malzemelerList.mapIndexed { i, m -> "${i+1}. $m" }.joinToString(". ")
            
        return ReaderResult.Success(text, ReaderAction.None)
    }

    // Mevcut adımı oku
    fun readCurrentStep(): ReaderResult {
        val proc = currentProcedure
            ?: return ReaderResult.Error("Aktif prosedür yok. " +
               "Bir prosedür başlatmak için 'prosedürü başlat' deyin.")

        if (currentStepIndex >= currentStepsList.size) {
            return ReaderResult.Success(
                "${proc.ad} prosedürü tamamlandı. Tebrikler!",
                ReaderAction.ProcedureComplete
            )
        }

        val step = currentStepsList[currentStepIndex]
        
        // TimerStep mantığını index'e veya step ismine göre eşleştiriyoruz
        val timerStep = proc.beklemeler.find { it.label.contains((currentStepIndex + 1).toString()) } 
            ?: proc.beklemeler.getOrNull(currentStepIndex)
            
        val waitTime = timerStep?.durationSeconds?.times(1000L) // ms'ye çeviriyoruz
        
        val stepText = buildString {
            append("Adım ${currentStepIndex + 1} / ${currentStepsList.size}: ")
            append(step)
            if (waitTime != null && waitTime > 0) {
                val minutes = waitTime / 60000
                val seconds = (waitTime % 60000) / 1000
                append(". Bu adım için ")
                if (minutes > 0) append("$minutes dakika ")
                if (seconds > 0) append("$seconds saniye ")
                append("beklemeniz gerekiyor.")
            }
        }

        return ReaderResult.Success(
            text = stepText,
            action = if (waitTime != null && waitTime > 0)
                ReaderAction.StartTimer(waitTime)
            else ReaderAction.None,
            stepNumber = currentStepIndex + 1,
            totalSteps = currentStepsList.size
        )
    }

    // Sonraki adım
    fun nextStep(): ReaderResult {
        val proc = currentProcedure
            ?: return ReaderResult.Error("Aktif prosedür yok")
        if (currentStepIndex < currentStepsList.size - 1) {
            currentStepIndex++
        }
        return readCurrentStep()
    }

    // Önceki adım
    fun previousStep(): ReaderResult {
        if (currentStepIndex > 0) currentStepIndex--
        return readCurrentStep()
    }

    // Belirli adıma git
    fun goToStep(stepNumber: Int): ReaderResult {
        val proc = currentProcedure
            ?: return ReaderResult.Error("Aktif prosedür yok")
        return if (stepNumber in 1..currentStepsList.size) {
            currentStepIndex = stepNumber - 1
            readCurrentStep()
        } else {
            ReaderResult.Error(
                "Geçersiz adım numarası. " +
                "1 ile ${currentStepsList.size} arasında bir adım belirtin."
            )
        }
    }

    // Prosedürü durdur
    fun stopProcedure(): ReaderResult {
        val name = currentProcedure?.ad ?: "Prosedür"
        currentProcedure = null
        currentStepIndex = 0
        currentStepsList = emptyList()
        return ReaderResult.Success(
            "$name prosedürü durduruldu.",
            ReaderAction.None
        )
    }

    fun getCurrentProgress(): Pair<Int, Int>? {
        if (currentProcedure == null) return null
        return Pair(currentStepIndex + 1, currentStepsList.size)
    }
}

data class ReaderResult(
    val text: String,
    val action: ReaderAction,
    val stepNumber: Int? = null,
    val totalSteps: Int? = null,
    val isError: Boolean = false
) {
    companion object {
        fun Success(text: String, action: ReaderAction,
                    stepNumber: Int? = null, totalSteps: Int? = null) =
            ReaderResult(text, action, stepNumber, totalSteps, false)
        fun Error(text: String) =
            ReaderResult(text, ReaderAction.None, isError = true)
    }
}

sealed class ReaderAction {
    object None : ReaderAction()
    object WaitForConfirmation : ReaderAction()
    object ProcedureComplete : ReaderAction()
    data class StartTimer(val durationMs: Long) : ReaderAction()
}

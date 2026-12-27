package com.labmate.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.labmate.app.data.ProcedureStep
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// Placeholder for Agent data class referenced in functions
data class Agent(
    val name: String,
    val type: String,
    val color: Int
)

// Updated ExperimentUiState to hold real steps
data class ExperimentUiState(
    val isLoading: Boolean = false,
    val currentStepIndex: Int = 0,
    val protocolSteps: List<ProcedureStep> = emptyList() // Initialize empty as requested
)

class ExperimentViewModel : ViewModel() {
    private val _state = MutableStateFlow(ExperimentUiState())
    val state = _state.asStateFlow()
    
    fun applyAgentToWells(wells: Set<String>, agent: Agent, amount: Float, unit: String) {
        // TODO: Implement applying agent to selected wells
    }
    
    fun applyAgentToTubes(tubes: Set<Int>, agent: Agent, amount: Float, unit: String) {
        // TODO: Implement applying agent to selected tubes
    }
    
    fun addProtocolStep(step: ProcedureStep) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _state.update { currentState ->
                    val updatedSteps = currentState.protocolSteps + step
                    currentState.copy(protocolSteps = updatedSteps)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("ExperimentVM", "Error adding protocol step: ${e.message}", e)
            }
        }
    }
    
    fun advanceToNextStep() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _state.update { currentState ->
                    val currentIdx = currentState.currentStepIndex
                    val steps = currentState.protocolSteps.toMutableList()
                    
                    if (currentIdx in steps.indices) {
                        // Complete current step with timestamp
                        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                        steps[currentIdx] = steps[currentIdx].copy(completedAt = timestamp)
                    }
                    
                    val nextIdx = if (currentIdx < steps.size - 1) currentIdx + 1 else currentIdx
                    currentState.copy(protocolSteps = steps, currentStepIndex = nextIdx)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("ExperimentVM", "Error advancing next step: ${e.message}", e)
            }
        }
    }
    
    fun saveExperiment() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // TODO: Implement saving experiment state to Room database or repository
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("ExperimentVM", "Error saving experiment: ${e.message}", e)
            }
        }
    }
    
    fun exportAsCsv(context: android.content.Context): android.net.Uri {
        val file = java.io.File(context.cacheDir, "experiment_data.csv")
        try {
            val writer = java.io.FileWriter(file)
            // Header
            writer.append("kuyucuk ID,madde adı,miktar,birim,notlar\n")
            // Mock data rows based on requested columns
            writer.append("A1,Antibiyotik,100,µL,Örnek 1\n")
            writer.append("A2,Bakteri Kültürü,1.2,mL,Kontrol\n")
            writer.append("B1,Tuz Çözeltisi,2.0,mL,Yıkama\n")
            writer.flush()
            writer.close()
            
            return android.net.Uri.fromFile(file)
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            return android.net.Uri.EMPTY
        }
    }
    
    fun exportAsPdf(context: android.content.Context, bitmap: android.graphics.Bitmap?): android.net.Uri {
        val file = java.io.File(context.cacheDir, "experiment_summary.pdf")
        try {
            val document = android.graphics.pdf.PdfDocument()
            val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 Size
            val page = document.startPage(pageInfo)
            val canvas = page.canvas
            val paint = android.graphics.Paint()
            
            // 1. Title
            paint.textSize = 18f
            paint.isFakeBoldText = true
            canvas.drawText("LabMate Deney Özeti", 50f, 50f, paint)
            
            // 2. Plate Visual (Bitmap)
            if (bitmap != null) {
                canvas.drawBitmap(bitmap, 50f, 80f, paint)
            } else {
                paint.textSize = 12f
                paint.isFakeBoldText = false
                canvas.drawText("[Plate Görseli Bulunamadı]", 50f, 100f, paint)
            }
            
            document.finishPage(page)
            document.writeTo(java.io.FileOutputStream(file))
            document.close()
            
            return android.net.Uri.fromFile(file)
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            return android.net.Uri.EMPTY
        }
    }
    
    fun shareFile(context: android.content.Context, uri: android.net.Uri, title: String) {
        if (uri == android.net.Uri.EMPTY) return
        
        val isPdf = uri.toString().endsWith(".pdf")
        val mimeType = if (isPdf) "application/pdf" else "text/csv"
        
        val shareIntent = androidx.core.app.ShareCompat.IntentBuilder(context)
            .setType(mimeType)
            .setStream(uri)
            .setSubject(title)
            .setText("LabMate üzerinden gönderilen deney verileri.")
            .intent
            
        context.startActivity(android.content.Intent.createChooser(shareIntent, "Veriyi Paylaş"))
    }
}

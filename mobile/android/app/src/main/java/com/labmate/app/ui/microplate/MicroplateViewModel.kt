package com.labmate.app.ui.microplate

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class MicroplateViewModel(
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(MicroplateUiState())
    val uiState: StateFlow<MicroplateUiState> = _uiState.asStateFlow()

    init {
        restoreState()
    }

    private fun restoreState() {
        val savedFormatStr = savedStateHandle.get<String>("format")
        val savedWellsJson = savedStateHandle.get<String>("wells_json")

        val format = savedFormatStr?.let { PlateFormat.valueOf(it) } ?: PlateFormat.PLATE_96

        var restoredWells: List<WellState>? = null
        if (savedWellsJson != null) {
            try {
                val type = object : TypeToken<List<WellState>>() {}.type
                restoredWells = Gson().fromJson(savedWellsJson, type)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        if (restoredWells != null) {
            val selectedId = restoredWells.find { it.isSelected }?.id
            _uiState.update { state ->
                state.copy(
                    format = format,
                    wells = restoredWells,
                    selectedWellId = selectedId,
                    multiSelectedIds = if (state.isMultiSelectMode && selectedId != null) setOf(selectedId) else emptySet()
                )
            }
        } else {
            // First launch, load sample data
            loadSampleData(format)
        }
    }

    fun saveState() {
        savedStateHandle["format"] = _uiState.value.format.name
        savedStateHandle["wells_json"] = Gson().toJson(_uiState.value.wells)
    }

    override fun onCleared() {
        saveState()
        super.onCleared()
    }

    fun toggleSelection(id: String) {
        _uiState.update { state ->
            if (state.isMultiSelectMode) {
                val newMultiSelected = if (state.multiSelectedIds.contains(id)) {
                    state.multiSelectedIds - id
                } else {
                    state.multiSelectedIds + id
                }
                state.copy(
                    multiSelectedIds = newMultiSelected,
                    wells = state.wells.map { it.copy(isSelected = newMultiSelected.contains(it.id)) }
                )
            } else {
                val newSelectedId = if (state.selectedWellId == id) null else id
                state.copy(
                    selectedWellId = newSelectedId,
                    wells = state.wells.map { it.copy(isSelected = it.id == newSelectedId) }
                )
            }
        }
    }

    fun toggleMultiSelect(id: String) {
        if (!_uiState.value.isMultiSelectMode) return
        _uiState.update { state ->
            val newMultiSelected = if (state.multiSelectedIds.contains(id)) {
                state.multiSelectedIds - id
            } else {
                state.multiSelectedIds + id
            }
            state.copy(
                multiSelectedIds = newMultiSelected,
                wells = state.wells.map { it.copy(isSelected = newMultiSelected.contains(it.id)) }
            )
        }
    }

    fun setWellType(id: String, type: WellType, label: String = "", style: WellContentStyle, opacity: Float = 1f) {
        _uiState.update { state ->
            state.copy(
                wells = state.wells.map {
                    if (it.id == id) it.copy(type = type, label = label, contentStyle = style, fillOpacity = opacity) else it
                }
            )
        }
    }

    fun setWellsType(ids: Set<String>, type: WellType, style: WellContentStyle) {
        _uiState.update { state ->
            state.copy(
                wells = state.wells.map {
                    if (ids.contains(it.id)) it.copy(type = type, contentStyle = style) else it
                }
            )
        }
    }

    fun clearSelection() {
        _uiState.update { state ->
            state.copy(
                selectedWellId = null,
                multiSelectedIds = emptySet(),
                wells = state.wells.map { it.copy(isSelected = false) }
            )
        }
    }

    fun clearAllWells() {
        _uiState.update { state ->
            state.copy(
                wells = state.format.generateEmptyWells()
            )
        }
    }

    fun changeFormat(format: PlateFormat) {
        _uiState.update {
            MicroplateUiState(format = format)
        }
    }

    fun enterMultiSelectMode() {
        _uiState.update { state ->
            val initialSet = state.selectedWellId?.let { setOf(it) } ?: emptySet()
            state.copy(
                isMultiSelectMode = true,
                multiSelectedIds = initialSet,
                selectedWellId = null,
                wells = state.wells.map { it.copy(isSelected = initialSet.contains(it.id)) }
            )
        }
    }

    fun exitMultiSelectMode() {
        _uiState.update { state ->
            val firstSelected = state.multiSelectedIds.firstOrNull()
            state.copy(
                isMultiSelectMode = false,
                multiSelectedIds = emptySet(),
                selectedWellId = firstSelected,
                wells = state.wells.map { it.copy(isSelected = it.id == firstSelected) }
            )
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            val allIds = state.wells.map { it.id }.toSet()
            state.copy(
                multiSelectedIds = allIds,
                wells = state.wells.map { it.copy(isSelected = true) }
            )
        }
    }

    fun selectRow(row: Char) {
        _uiState.update { state ->
            val rowIds = state.wells.filter { it.row == row }.map { it.id }.toSet()
            val newMultiSelected = state.multiSelectedIds + rowIds
            state.copy(
                multiSelectedIds = newMultiSelected,
                wells = state.wells.map { it.copy(isSelected = newMultiSelected.contains(it.id)) }
            )
        }
    }

    fun selectCol(col: Int) {
        _uiState.update { state ->
            val colIds = state.wells.filter { it.col == col }.map { it.id }.toSet()
            val newMultiSelected = state.multiSelectedIds + colIds
            state.copy(
                multiSelectedIds = newMultiSelected,
                wells = state.wells.map { it.copy(isSelected = newMultiSelected.contains(it.id)) }
            )
        }
    }

    fun invertSelection() {
        _uiState.update { state ->
            val allIds = state.wells.map { it.id }.toSet()
            val newMultiSelected = allIds - state.multiSelectedIds
            state.copy(
                multiSelectedIds = newMultiSelected,
                wells = state.wells.map { it.copy(isSelected = newMultiSelected.contains(it.id)) }
            )
        }
    }

    fun loadSampleData(format: PlateFormat = PlateFormat.PLATE_96) {
        _uiState.update { state ->
            val newWells = format.generateEmptyWells().toMutableList()

            fun update(id: String, type: WellType, style: WellContentStyle, label: String = "", opacity: Float = 1f, isSelected: Boolean = false, isActive: Boolean = false) {
                val index = newWells.indexOfFirst { it.id == id }
                if (index != -1) {
                    newWells[index] = newWells[index].copy(
                        type = type, contentStyle = style, label = label, fillOpacity = opacity, isSelected = isSelected, isActive = isActive
                    )
                }
            }

            when (format) {
                PlateFormat.PLATE_96 -> {
                    update("A1", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "CTL", isSelected = true)
                    update("A2", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "CTL")
                    update("B5", WellType.TARGET, WellContentStyle.FILLED_RED, "TGT")
                    update("C5", WellType.TARGET, WellContentStyle.FILLED_RED, "TGT")
                    update("F11", WellType.TARGET, WellContentStyle.FILLED_RED, "TGT")
                    update("G11", WellType.TARGET, WellContentStyle.FILLED_RED, "TGT")
                    update("H12", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "CTL")
                    update("C1", WellType.ERROR, WellContentStyle.FILLED_RED, "ERR")
                }
                PlateFormat.PLATE_24 -> {
                    update("A1", WellType.SAMPLE, WellContentStyle.FILLED_RED, "S01")
                    update("A2", WellType.SAMPLE, WellContentStyle.FILLED_RED, "S02")
                    update("A3", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, "REF", isActive = true)
                    update("B1", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "+2")
                    update("B2", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "+2")
                    update("B4", WellType.SAMPLE, WellContentStyle.FILLED_RED, "S03")
                    update("B5", WellType.SAMPLE, WellContentStyle.FILLED_RED, "S04")
                    update("C1", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "-1", 0.4f)
                    update("C3", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, "REF")
                    update("C6", WellType.SAMPLE, WellContentStyle.FILLED_RED, "S05")
                }
                PlateFormat.PLATE_48 -> {
                    update("A1", WellType.CONTROL, WellContentStyle.FILLED_BLUE)
                    update("A2", WellType.CONTROL, WellContentStyle.FILLED_BLUE)
                    update("A6", WellType.TARGET, WellContentStyle.FILLED_RED)
                    update("B1", WellType.CONTROL, WellContentStyle.FILLED_BLUE, opacity = 0.6f)
                    update("B2", WellType.CONTROL, WellContentStyle.FILLED_BLUE, opacity = 0.6f)
                    update("B5", WellType.TARGET, WellContentStyle.FILLED_RED, isSelected = true)
                    update("C1", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, opacity = 0.4f)
                    update("C2", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, opacity = 0.5f)
                    update("C3", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, opacity = 0.6f)
                    update("C4", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, opacity = 0.7f)
                    update("C5", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, opacity = 0.8f)
                    update("D1", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, opacity = 0.9f)
                    update("D2", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, opacity = 1.0f)
                    update("D7", WellType.TARGET, WellContentStyle.FILLED_RED, opacity = 0.5f)
                    update("E4", WellType.CONTROL, WellContentStyle.FILLED_BLUE, opacity = 0.3f)
                    update("E5", WellType.CONTROL, WellContentStyle.FILLED_BLUE, opacity = 0.3f)
                }
                PlateFormat.PLATE_12 -> {
                    update("A1", WellType.SAMPLE, WellContentStyle.FILLED_RED, "ABC")
                    update("A4", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, "XYZ")
                    update("B2", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "+12")
                    update("B3", WellType.CONTROL, WellContentStyle.FILLED_BLUE, "+14")
                    update("C1", WellType.ERROR, WellContentStyle.FILLED_RED, "ERR")
                    update("C4", WellType.REFERENCE, WellContentStyle.FILLED_BROWN, "CTL")
                }
            }
            
            val selectedId = newWells.find { it.isSelected }?.id
            
            state.copy(
                wells = newWells,
                selectedWellId = selectedId,
                multiSelectedIds = if (selectedId != null && state.isMultiSelectMode) setOf(selectedId) else state.multiSelectedIds
            )
        }
    }
}

package com.labmate.app.ui.microplate

enum class WellContentStyle { EMPTY, FILLED_RED, FILLED_BLUE, FILLED_BROWN, FILLED_GRAY }

enum class WellType { EMPTY, TARGET, CONTROL, REFERENCE, ERROR, SAMPLE }

data class WellState(
    val id: String,           // "A1", "B12" (dolgusuz sütun rakamı — LabState.wellStates anahtarı)
    val row: Char,            // 'A'..'H'
    val col: Int,             // 1..12
    val type: WellType = WellType.EMPTY,
    val label: String = "",   // "CTL", "TGT", "REF", "ERR", "S01" vb.
    val contentStyle: WellContentStyle = WellContentStyle.EMPTY,
    val fillOpacity: Float = 1f,    // 0.3f..1.0f — 48-well'de kullanılan opacity gradyanı
    val isSelected: Boolean = false,
    val isActive: Boolean = false   // well-active class karşılığı (primary dot badge)
)

enum class PlateFormat(
    val rows: List<Char>,
    val cols: Int,
    val displayName: String,
    val wellSizeDp: Int,
    val gapDp: Int
) {
    PLATE_12(('A'..'C').toList(), 4,  "12-Well", 80, 16),
    PLATE_24(('A'..'D').toList(), 6,  "24-Well", 52, 8),
    PLATE_48(('A'..'F').toList(), 8,  "48-Well", 40, 4),
    PLATE_96(('A'..'H').toList(), 12, "96-Well", 32, 4);

    val totalWells: Int get() = rows.size * cols

    fun generateEmptyWells(): List<WellState> =
        rows.flatMap { row ->
            (1..cols).map { col ->
                WellState(
                    id = "$row$col",
                    row = row, col = col
                )
            }
        }
}

data class MicroplateUiState(
    val format: PlateFormat = PlateFormat.PLATE_96,
    val wells: List<WellState> = PlateFormat.PLATE_96.generateEmptyWells(),
    val selectedWellId: String? = null,
    val isMultiSelectMode: Boolean = false,
    val multiSelectedIds: Set<String> = emptySet()
) {
    fun wellAt(row: Char, col: Int) = wells.find { it.row == row && it.col == col }
    val selectedWell get() = wells.find { it.id == selectedWellId }
    val filledCount get() = wells.count { it.type != WellType.EMPTY }
    val fillRatio get() = filledCount.toFloat() / wells.size
}

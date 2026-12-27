package com.labmate.app.logic

import com.labmate.app.data.CellData

object FormulaEngine {
    fun evaluate(formula: String, data: List<List<CellData>>): String {
        if (!formula.startsWith("=")) return formula
        
        val expression = formula.substring(1).uppercase().trim()
        
        return try {
            when {
                expression.startsWith("SUM(") -> evaluateSum(expression, data)
                expression.startsWith("AVERAGE(") -> evaluateAverage(expression, data)
                expression.startsWith("MIN(") -> evaluateMin(expression, data)
                expression.startsWith("MAX(") -> evaluateMax(expression, data)
                else -> "ERROR: Unknown Func"
            }
        } catch (e: Exception) {
            "ERROR: Eval"
        }
    }

    private fun evaluateSum(expression: String, data: List<List<CellData>>): String {
        val range = expression.substringAfter("(").substringBeforeLast(")")
        val values = getRangeValues(range, data)
        return values.sum().toString()
    }

    private fun evaluateAverage(expression: String, data: List<List<CellData>>): String {
        val range = expression.substringAfter("(").substringBeforeLast(")")
        val values = getRangeValues(range, data)
        if (values.isEmpty()) return "0"
        return (values.sum() / values.size).toString()
    }

    private fun evaluateMin(expression: String, data: List<List<CellData>>): String {
        val range = expression.substringAfter("(").substringBeforeLast(")")
        val values = getRangeValues(range, data)
        return (values.minOrNull() ?: 0).toString()
    }

    private fun evaluateMax(expression: String, data: List<List<CellData>>): String {
        val range = expression.substringAfter("(").substringBeforeLast(")")
        val values = getRangeValues(range, data)
        return (values.maxOrNull() ?: 0).toString()
    }

    private fun getRangeValues(range: String, data: List<List<CellData>>): List<Double> {
        val parts = range.split(":")
        if (parts.size != 2) return emptyList()
        
        val start = parseRef(parts[0])
        val end = parseRef(parts[1])
        
        val startRow = minOf(start.first, end.first)
        val endRow = maxOf(start.first, end.first)
        val startCol = minOf(start.second, end.second)
        val endCol = maxOf(start.second, end.second)

        val values = mutableListOf<Double>()
        for (r in startRow..endRow) {
            for (c in startCol..endCol) {
                val cellValue = data.getOrNull(r)?.getOrNull(c)?.value ?: ""
                cellValue.toDoubleOrNull()?.let { values.add(it) }
            }
        }
        return values
    }

    private fun parseRef(ref: String): Pair<Int, Int> {
        val colStr = ref.takeWhile { it.isLetter() }
        val rowStr = ref.dropWhile { it.isLetter() }
        
        var col = 0
        for (char in colStr) {
            col = col * 26 + (char - 'A' + 1)
        }
        val row = (rowStr.toIntOrNull() ?: 1) - 1
        return row to (col - 1)
    }
}

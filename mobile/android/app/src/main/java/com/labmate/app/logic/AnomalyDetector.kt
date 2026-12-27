package com.labmate.app.logic

import kotlin.math.pow
import kotlin.math.sqrt

data class Anomaly(
    val row: Int,
    val col: Int,
    val value: Double,
    val mean: Double,
    val stdDev: Double
)

object AnomalyDetector {

    fun detectAnomalies(content: String, extension: String): List<Anomaly> {
        val delimiter = when (extension.lowercase()) {
            "csv" -> detectCsvDelimiter(content)
            "tsv", "xls", "xlsx", "ods" -> "\t"
            else -> return emptyList()
        }

        val lines = content.split("\n").filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()

        val grid = lines.map { it.split(delimiter).map { cell -> cell.trim() } }
        val numCols = grid.maxOfOrNull { it.size } ?: 0
        val anomalies = mutableListOf<Anomaly>()

        for (col in 0 until numCols) {
            val numericValues = mutableListOf<Pair<Int, Double>>()
            for (row in grid.indices) {
                if (col < grid[row].size) {
                    val cellText = grid[row][col].replace(",", ".") // Handle European decimal comma
                    cellText.toDoubleOrNull()?.let {
                        numericValues.add(row to it)
                    }
                }
            }

            // We need at least 3 values to reasonably calculate variance/outliers
            if (numericValues.size >= 3) {
                val values = numericValues.map { it.second }
                val mean = values.average()
                val variance = values.map { (it - mean).pow(2) }.average()
                val stdDev = sqrt(variance)

                if (stdDev > 0) {
                    for ((row, value) in numericValues) {
                        val zScore = (value - mean) / stdDev
                        // Z-score > 3 is a common threshold for outliers
                        if (kotlin.math.abs(zScore) > 3.0) {
                            anomalies.add(Anomaly(row, col, value, mean, stdDev))
                        }
                    }
                }
            }
        }

        return anomalies
    }

    private fun detectCsvDelimiter(content: String): String {
        val firstLine = content.lineSequence().firstOrNull() ?: return ","
        val counts = mapOf(
            "," to firstLine.count { it == ',' },
            ";" to firstLine.count { it == ';' },
            "\t" to firstLine.count { it == '\t' }
        )
        return counts.maxByOrNull { it.value }?.key ?: ","
    }
}

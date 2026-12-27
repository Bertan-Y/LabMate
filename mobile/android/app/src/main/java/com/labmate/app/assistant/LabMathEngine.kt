package com.labmate.app.assistant

import net.objecthunter.exp4j.ExpressionBuilder

class LabMathEngine {

    // ─── GENEL HESAP ───────────────────────────────
    fun calculate(expression: String): MathResult {
        return try {
            val result = ExpressionBuilder(expression).build().evaluate()
            MathResult.Success(
                result = result,
                formatted = formatNumber(result),
                explanation = "$expression = ${formatNumber(result)}"
            )
        } catch (e: Exception) {
            MathResult.Error("İfade anlaşılamadı: $expression")
        }
    }

    // ─── MOL HESABI ────────────────────────────────
    // n = m / M   (mol = gram / g·mol⁻¹)
    fun calculateMoles(
        massGram: Double,
        molarMassGperMol: Double
    ): MathResult {
        if (molarMassGperMol == 0.0)
            return MathResult.Error("Molar kütle sıfır olamaz")
        val moles = massGram / molarMassGperMol
        return MathResult.Success(
            result = moles,
            formatted = "${formatNumber(moles)} mol",
            explanation = "n = m / M = $massGram g / $molarMassGperMol g·mol⁻¹" +
                          " = ${formatNumber(moles)} mol"
        )
    }

    // Kütle hesabı: m = n × M
    fun calculateMass(
        moles: Double,
        molarMassGperMol: Double
    ): MathResult {
        val mass = moles * molarMassGperMol
        return MathResult.Success(
            result = mass,
            formatted = "${formatNumber(mass)} g",
            explanation = "m = n × M = $moles mol × $molarMassGperMol g·mol⁻¹" +
                          " = ${formatNumber(mass)} g"
        )
    }

    // ─── SEYRELTME HESABI ──────────────────────────
    // C1×V1 = C2×V2
    fun calculateDilution(
        c1: Double?, v1: Double?,
        c2: Double?, v2: Double?
    ): MathResult {
        val nullCount = listOf(c1, v1, c2, v2).count { it == null }
        if (nullCount != 1)
            return MathResult.Error(
                "C1V1=C2V2 için 3 değer verilmeli, 1 bilinmeyen olmalı.\n" +
                "Örnek: '0.5 molar 100 mL seyrelt 0.1 molar kaç mL'"
            )

        return when {
            c1 == null -> {
                val result = (c2!! * v2!!) / v1!!
                MathResult.Success(result,
                    "${formatNumber(result)} M",
                    "C1 = C2×V2 / V1 = $c2×$v2 / $v1 = ${formatNumber(result)} M"
                )
            }
            v1 == null -> {
                val result = (c2!! * v2!!) / c1
                MathResult.Success(result,
                    "${formatNumber(result)} mL",
                    "V1 = C2×V2 / C1 = $c2×$v2 / $c1 = ${formatNumber(result)} mL"
                )
            }
            c2 == null -> {
                val result = (c1 * v1) / v2!!
                MathResult.Success(result,
                    "${formatNumber(result)} M",
                    "C2 = C1×V1 / V2 = $c1×$v1 / $v2 = ${formatNumber(result)} M"
                )
            }
            else -> {
                val result = (c1 * v1) / c2
                MathResult.Success(result,
                    "${formatNumber(result)} mL",
                    "V2 = C1×V1 / C2 = $c1×$v1 / $c2 = ${formatNumber(result)} mL"
                )
            }
        }
    }

    // ─── ORAN ORANTIORAN ──────────────────────────────────
    // a/b = c/x → x = (b×c)/a
    fun calculateRatio(a: Double, b: Double, c: Double): MathResult {
        if (a == 0.0) return MathResult.Error("Bölen sıfır olamaz")
        val x = (b * c) / a
        return MathResult.Success(
            result = x,
            formatted = formatNumber(x),
            explanation = "$a / $b = $c / x  →  x = ($b × $c) / $a" +
                          " = ${formatNumber(x)}"
        )
    }

    // ─── YÜZDE HESABI ──────────────────────────────
    fun calculatePercent(value: Double, total: Double): MathResult {
        if (total == 0.0) return MathResult.Error("Toplam sıfır olamaz")
        val percent = (value / total) * 100
        return MathResult.Success(
            result = percent,
            formatted = "%${formatNumber(percent)}",
            explanation = "($value / $total) × 100 = %${formatNumber(percent)}"
        )
    }

    // ─── BİRİM DÖNÜŞÜM ─────────────────────────────
    fun convertUnit(
        value: Double, from: String, to: String
    ): MathResult {
        val toBase = mapOf(
            "mol" to 1.0, "mmol" to 1e-3, "µmol" to 1e-6, "nmol" to 1e-9,
            "L" to 1.0, "mL" to 1e-3, "µL" to 1e-6,
            "g" to 1.0, "mg" to 1e-3, "µg" to 1e-6, "kg" to 1e3,
            "M" to 1.0, "mM" to 1e-3, "µM" to 1e-6, "nM" to 1e-9
        )
        val fromFactor = toBase[from]
            ?: return MathResult.Error("Bilinmeyen birim: $from")
        val toFactor = toBase[to]
            ?: return MathResult.Error("Bilinmeyen birim: $to")
        val result = value * fromFactor / toFactor
        return MathResult.Success(
            result = result,
            formatted = "${formatNumber(result)} $to",
            explanation = "$value $from = ${formatNumber(result)} $to"
        )
    }

    // ─── YARDIMCI ──────────────────────────────────
    private fun formatNumber(value: Double): String {
        return if (value == kotlin.math.floor(value) && !value.isInfinite())
            value.toLong().toString()
        else "%.4g".format(value)
    }
}

sealed class MathResult {
    data class Success(
        val result: Double,
        val formatted: String,
        val explanation: String
    ) : MathResult()
    data class Error(val message: String) : MathResult()
}

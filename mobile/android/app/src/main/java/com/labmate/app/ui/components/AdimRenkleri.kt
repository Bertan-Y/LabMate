package com.labmate.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

val olcumArkaplani: Color = Color(0xFFEDE7F6)

val olcumVurguRengi: Color = Color(0xFF512DA8)

val olcumArkaplaniKoyu: Color = Color(0xFF331B4F)

val olcumVurguRengiKoyu: Color = Color(0xFFD1C4E9)

private val beklemeTonlari = listOf(
    Color(0xFFFCE4EC),
    Color(0xFFFFF3E0),
    Color(0xFFFFFDE7),
    Color(0xFFE8F5E9),
    Color(0xFFE3F2FD),
    Color(0xFFE0F2F1)
)

private val beklemeTonlariKoyu = listOf(
    Color(0xFF4A152B),
    Color(0xFF4A2511),
    Color(0xFF423510),
    Color(0xFF143821),
    Color(0xFF122A46),
    Color(0xFF103633)
)

private val beklemeVurguTonlari = listOf(
    Color(0xFF880E4F),
    Color(0xFFE65100),
    Color(0xFFF57F17),
    Color(0xFF2E7D32),
    Color(0xFF1565C0),
    Color(0xFF00695C)
)

private val beklemeVurguTonlariKoyu = listOf(
    Color(0xFFF48FB1),
    Color(0xFFFFB74D),
    Color(0xFFFFF176),
    Color(0xFF81C784),
    Color(0xFF64B5F6),
    Color(0xFF4DB6AC)
)

private fun beklemeKovasi(durationSeconds: Int): Int {
    val s = durationSeconds.coerceAtLeast(0)
    return when {
        s < 60 -> 0
        s < 5 * 60 -> 1
        s < 15 * 60 -> 2
        s < 60 * 60 -> 3
        s < 6 * 60 * 60 -> 4
        else -> 5
    }
}

fun beklemeRengi(durationSeconds: Int): Color = beklemeTonlari[beklemeKovasi(durationSeconds)]

fun beklemeRengiKoyu(durationSeconds: Int): Color = beklemeTonlariKoyu[beklemeKovasi(durationSeconds)]

fun beklemeVurguRengi(durationSeconds: Int): Color =
    beklemeVurguTonlari[beklemeKovasi(durationSeconds)]

fun beklemeVurguRengiKoyu(durationSeconds: Int): Color =
    beklemeVurguTonlariKoyu[beklemeKovasi(durationSeconds)]

fun adimArkaplanRenkBaz(
    type: String,
    durationSeconds: Int,
    eylemArkaplan: Color,
    koyuTema: Boolean = false
): Color =
    when (type) {
        "WAIT" -> if (koyuTema) beklemeRengiKoyu(durationSeconds) else beklemeRengi(durationSeconds)
        "MEASUREMENT" -> if (koyuTema) olcumArkaplaniKoyu else olcumArkaplani
        else -> eylemArkaplan
    }

fun adimVurguRenkBaz(
    type: String,
    durationSeconds: Int,
    eylemVurgu: Color,
    koyuTema: Boolean = false
): Color =
    when (type) {
        "WAIT" -> if (koyuTema) beklemeVurguRengiKoyu(durationSeconds) else beklemeVurguRengi(durationSeconds)
        "MEASUREMENT" -> if (koyuTema) olcumVurguRengiKoyu else olcumVurguRengi
        else -> eylemVurgu
    }

@Composable
fun adimKoyuTemaMi(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

@Composable
fun adimArkaplanRenk(type: String, durationSeconds: Int): Color {
    val koyu = adimKoyuTemaMi()
    return adimArkaplanRenkBaz(
        type = type,
        durationSeconds = durationSeconds,
        eylemArkaplan = MaterialTheme.colorScheme.primaryContainer,
        koyuTema = koyu
    )
}

@Composable
fun adimVurguRengi(type: String, durationSeconds: Int): Color {
    val koyu = adimKoyuTemaMi()
    return adimVurguRenkBaz(
        type = type,
        durationSeconds = durationSeconds,
        eylemVurgu = MaterialTheme.colorScheme.primary,
        koyuTema = koyu
    )
}

@Composable
fun adimMetinRengi(type: String): Color {
    val koyu = adimKoyuTemaMi()
    return when {
        type == "WAIT" || type == "MEASUREMENT" -> if (koyu) Color(0xFFF5F0F7) else Color.Black
        else -> if (koyu) MaterialTheme.colorScheme.onPrimaryContainer else Color.Black
    }
}

package com.labmate.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun parseMiktarMetni(metin: String): Double? =
    metin.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

fun miktarDogrulamaHatasi(metin: String, zorunlu: Boolean = true): String? {
    val temiz = metin.trim()
    if (temiz.isEmpty()) return if (zorunlu) "Miktar alanı zorunludur." else null
    val sayi = parseMiktarMetni(temiz) ?: return "Geçerli bir sayı girin."
    return if (sayi < 0.0) "Miktar negatif olamaz." else null
}

fun hacimMetni(deger: Double?): String {
    if (deger == null) return ""
    val tamSayi = deger.toLong()
    return if (deger == tamSayi.toDouble()) tamSayi.toString() else deger.toString()
}

/**
 * Hazır birim modeli: sembol ("mL", "µL", "g", vb.) ve Türkçe tam ad ("mililitre", "mikro litre", vb.).
 */
data class HazirBirim(
    val sembol: String,
    val ad: String,
    val etiket: String = if (ad.equals(sembol, ignoreCase = true)) ad else "$ad ($sembol)"
)

/**
 * Kullanıcı isteği doğrultusunda madde ve biyolojik örnek ekleme kısımlarına sunulan hazır birim seçenekleri:
 * mililitre, litre, mikro litre, gram, kilogram, mili gram, mikrogram, adet.
 */
val STANDART_HAZIR_BIRIMLER: List<HazirBirim> = listOf(
    HazirBirim("mL", "mililitre"),
    HazirBirim("L", "litre"),
    HazirBirim("µL", "mikro litre"),
    HazirBirim("mg", "mili gram"),
    HazirBirim("g", "gram"),
    HazirBirim("kg", "kilogram"),
    HazirBirim("µg", "mikrogram"),
    HazirBirim("adet", "adet", "adet")
)

/**
 * Serbest metin destekli hazır birim seçici.
 * Kullanıcı klavyeden dilediğini yazabilir, hazır birimlerden açılır menüden seçebilir.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SerbestBirimSecici(
    birim: String,
    onBirimChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Birim",
    ekstraBirimler: List<HazirBirim> = emptyList(),
    singleLine: Boolean = true
) {
    var expanded by remember { mutableStateOf(false) }
    val tumBirimler = remember(ekstraBirimler) {
        STANDART_HAZIR_BIRIMLER + ekstraBirimler.filter { eb ->
            STANDART_HAZIR_BIRIMLER.none { it.sembol.equals(eb.sembol, ignoreCase = true) }
        }
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = birim,
            onValueChange = {
                onBirimChange(it)
                expanded = false
            },
            label = { Text(label) },
            singleLine = singleLine,
            shape = RoundedCornerShape(10.dp),
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            tumBirimler.forEach { hb ->
                DropdownMenuItem(
                    text = { Text(hb.etiket, fontSize = 13.sp) },
                    onClick = {
                        onBirimChange(hb.sembol)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * Tek tıkla hızlı birim seçimi sağlayan yatay chip şeridi.
 */
@Composable
fun HazirBirimCipleri(
    seciliBirim: String,
    onBirimSec: (String) -> Unit,
    modifier: Modifier = Modifier,
    ekstraBirimler: List<HazirBirim> = emptyList()
) {
    val tumBirimler = remember(ekstraBirimler) {
        STANDART_HAZIR_BIRIMLER + ekstraBirimler.filter { eb ->
            STANDART_HAZIR_BIRIMLER.none { it.sembol.equals(eb.sembol, ignoreCase = true) }
        }
    }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        items(tumBirimler) { hb ->
            val isSecili = seciliBirim.trim().equals(hb.sembol, ignoreCase = true) ||
                    seciliBirim.trim().equals(hb.ad, ignoreCase = true)
            SuggestionChip(
                onClick = { onBirimSec(hb.sembol) },
                label = { Text(hb.sembol, fontSize = 11.sp) },
                colors = SuggestionChipDefaults.suggestionChipColors(
                    containerColor = if (isSecili) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    labelColor = if (isSecili) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                ),
                border = if (isSecili) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
            )
        }
    }
}

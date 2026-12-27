package com.labmate.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.Ingredient
import com.labmate.app.data.EnvanterKayit
import com.labmate.app.logic.HesapMotoru

/**
 * Prosedür çalıştırılırken (STEP 0), derişim/çözelti olarak tanımlanmış malzemeye
 * tıklandığında açılan dinamik Çözelti Hazırlama Bottom Sheet'i.
 *
 * Kullanıcı tampon/nihai çözelti hacmini (örn. 50 mL, 100 mL, 250 mL, 500 mL, 1 L)
 * seçip veya klavyeden dilediği hacmi girdiğinde, tartılması gereken katı kütlesini
 * (veya eklenecek sıvı hacmini) ve hazırlama talimatını anında hesaplar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CozeltiHazirlamaBottomSheet(
    malzeme: Ingredient,
    envanterKayit: EnvanterKayit?,
    onDismiss: () -> Unit
) {
    val modalBottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Başlangıç hacmi: malzemedeki hedef hacim veya varsayılan 100 mL
    val baslangicHacmi = malzeme.hazirlamaHacmiMl?.takeIf { it > 0 } ?: 100.0
    var hedefHacimMetin by remember { mutableStateOf(if (baslangicHacmi % 1.0 == 0.0) baslangicHacmi.toInt().toString() else baslangicHacmi.toString()) }
    var hedefHacimBirimi by remember { mutableStateOf("mL") } // mL veya L

    // Molekül ağırlığı: malzemedeki -> envanterdeki -> veya kullanıcının yerinde girebileceği alan
    val mwKayitli = malzeme.molAgirligi ?: envanterKayit?.molAgirligi
    var manuelMwMetin by remember { mutableStateOf(mwKayitli?.toString() ?: "") }

    val seciliBirim = (malzeme.derisimBirimi ?: malzeme.birim).trim()
    val derisimSayi = malzeme.miktar.trim().replace(",", ".").toDoubleOrNull() ?: 0.0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalBottomSheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Başlık
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Science,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Çözelti Hazırlama Asistanı",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Kapat")
                }
            }

            Spacer(Modifier.height(10.dp))

            // Malzeme ve İstenen Derişim Bilgi Kartı
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            malzeme.isim,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (malzeme.aciklama.isNotBlank()) {
                            Text(
                                malzeme.aciklama,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            "${malzeme.miktar} $seciliBirim",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Hedef Tampon / Çözelti Hacmi Seçimi
            Text(
                "🧪 Hazırlamak İstediğiniz Nihai Hacim:",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))

            // Hızlı hacim çipleri
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(50, 100, 250, 500, 1000).forEach { hacim ->
                    val etiket = if (hacim >= 1000) "1 L" else "$hacim mL"
                    val secili = (hedefHacimBirimi == "mL" && hedefHacimMetin == hacim.toString()) ||
                            (hedefHacimBirimi == "L" && hacim == 1000 && (hedefHacimMetin == "1" || hedefHacimMetin == "1.0"))
                    FilterChip(
                        selected = secili,
                        onClick = {
                            if (hacim >= 1000) {
                                hedefHacimMetin = "1000"
                                hedefHacimBirimi = "mL"
                            } else {
                                hedefHacimMetin = hacim.toString()
                                hedefHacimBirimi = "mL"
                            }
                        },
                        label = { Text(etiket, fontSize = 11.sp) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = hedefHacimMetin,
                    onValueChange = { hedefHacimMetin = it },
                    label = { Text("Hedef Hacim") },
                    modifier = Modifier.weight(1.5f),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )

                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = hedefHacimBirimi == "mL",
                        onClick = { hedefHacimBirimi = "mL" },
                        label = { Text("mL", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = hedefHacimBirimi == "L",
                        onClick = { hedefHacimBirimi = "L" },
                        label = { Text("L", fontSize = 12.sp) }
                    )
                }
            }

            // Molekül Ağırlığı Girdisi (eğer Molarite/mM/µM ise gereklidir)
            val isMolarGrup = seciliBirim.equals("M", ignoreCase = true) ||
                    seciliBirim.equals("mM", ignoreCase = true) ||
                    seciliBirim.equals("µM", ignoreCase = true) ||
                    seciliBirim.equals("uM", ignoreCase = true)

            if (isMolarGrup) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = manuelMwMetin,
                    onValueChange = { manuelMwMetin = it },
                    label = { Text("Molekül Ağırlığı (MW - g/mol)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        Text(
                            if (mwKayitli != null) "Envanterden otomatik alındı (${mwKayitli} g/mol)."
                            else "Molarite hesabı için lütfen molekül ağırlığını girin.",
                            fontSize = 10.sp
                        )
                    }
                )
            }

            Spacer(Modifier.height(16.dp))

            // ── HESAPLAMA MOTORU ──────────────────────────────────────────────
            val hacimMl = hedefHacimMetin.trim().replace(",", ".").toDoubleOrNull()?.let {
                if (hedefHacimBirimi == "L") it * 1000.0 else it
            } ?: 0.0

            val aktifMw = manuelMwMetin.trim().replace(",", ".").toDoubleOrNull()

            val hesaplamaSonucu = remember(derisimSayi, seciliBirim, hacimMl, aktifMw) {
                hesaplaCozelti(derisimSayi, seciliBirim, hacimMl, aktifMw)
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "📋 HAZIRLAMA REÇETESİ",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    Spacer(Modifier.height(8.dp))

                    if (hesaplamaSonucu.hata != null) {
                        Text(
                            hesaplamaSonucu.hata,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 13.sp
                        )
                    } else {
                        // Vurgulu ana miktar
                        Text(
                            hesaplamaSonucu.anaGerekenMetni,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Spacer(Modifier.height(8.dp))

                        // Adım adım laboratuvar protokol talimatı
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            hesaplamaSonucu.talimatAdimlari.forEachIndexed { idx, adim ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        "${idx + 1}. ",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        adim,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

private data class CozeltiHesapSonucu(
    val anaGerekenMetni: String = "",
    val talimatAdimlari: List<String> = emptyList(),
    val hata: String? = null
)

private fun hesaplaCozelti(
    derisim: Double,
    birim: String,
    hacimMl: Double,
    mw: Double?
): CozeltiHesapSonucu {
    if (derisim <= 0.0) {
        return CozeltiHesapSonucu(hata = "Lütfen geçerli bir derişim girin.")
    }
    if (hacimMl <= 0.0) {
        return CozeltiHesapSonucu(hata = "Lütfen geçerli bir hedef hacim girin.")
    }

    val b = birim.trim().lowercase()
    val hedefHacimGorunum = if (hacimMl >= 1000.0 && hacimMl % 1000.0 == 0.0) "${(hacimMl / 1000.0).toInt()} L" else "${hacimMl} mL"
    val cozenTahmini = if (hacimMl > 20) (hacimMl * 0.8).toInt() else (hacimMl * 0.7).toInt()

    when {
        // Molarite (M, mM, µM)
        b == "m" || b == "mm" || b == "µm" || b == "um" -> {
            if (mw == null || mw <= 0.0) {
                return CozeltiHesapSonucu(hata = "Molarite hesabı yapabilmek için molekül ağırlığı (MW) girilmelidir.")
            }
            val molarKatsayi = when (b) {
                "mm" -> 1e-3
                "µm", "um" -> 1e-6
                else -> 1.0
            }
            val molariteM = derisim * molarKatsayi
            val gerekenGram = HesapMotoru.hesaplaKutle(molariteM, hacimMl, mw)

            val (miktarStr, birimStr) = when {
                gerekenGram < 1e-3 -> Pair(String.format(java.util.Locale.US, "%.2f", gerekenGram * 1e6), "µg")
                gerekenGram < 1.0 -> Pair(String.format(java.util.Locale.US, "%.2f", gerekenGram * 1e3), "mg")
                else -> Pair(String.format(java.util.Locale.US, "%.3f", gerekenGram), "g")
            }

            val anaMetin = "Tartılacak Katı: $miktarStr $birimStr"
            val adimlar = listOf(
                "Hassas terazide tam olarak $miktarStr $birimStr madde tartın.",
                "Yaklaşık $cozenTahmini mL çözücü (örn. distile su veya tampon) içerisinde katı tamamen çözünene kadar karıştırın.",
                "Çözünme tamamlandıktan sonra hacmi ölçülü bir kapta (mezür/balon joje) tam $hedefHacimGorunum'ye tamamlayın."
            )
            return CozeltiHesapSonucu(anaMetin, adimlar)
        }

        // % w/v (Ağırlık / Hacim)
        b.contains("w/v") || b == "%" -> {
            // %1 w/v = 100 mL'de 1 gram
            val gerekenGram = (derisim / 100.0) * hacimMl
            val (miktarStr, birimStr) = when {
                gerekenGram < 1e-3 -> Pair(String.format(java.util.Locale.US, "%.2f", gerekenGram * 1e6), "µg")
                gerekenGram < 1.0 -> Pair(String.format(java.util.Locale.US, "%.2f", gerekenGram * 1e3), "mg")
                else -> Pair(String.format(java.util.Locale.US, "%.3f", gerekenGram), "g")
            }
            val anaMetin = "Tartılacak Katı: $miktarStr $birimStr (%$derisim w/v)"
            val adimlar = listOf(
                "Hassas terazide $miktarStr $birimStr madde tartın.",
                "Yaklaşık $cozenTahmini mL çözücüde tamamen çözün.",
                "Son hacmi tam $hedefHacimGorunum çizgisine tamamlayın."
            )
            return CozeltiHesapSonucu(anaMetin, adimlar)
        }

        // % v/v (Hacim / Hacim)
        b.contains("v/v") -> {
            // %1 v/v = 100 mL'de 1 mL sıvı
            val gerekenMilliLitre = (derisim / 100.0) * hacimMl
            val (hacimStr, birimStr) = if (gerekenMilliLitre < 1.0) {
                Pair(String.format(java.util.Locale.US, "%.1f", gerekenMilliLitre * 1000.0), "µL")
            } else {
                Pair(String.format(java.util.Locale.US, "%.2f", gerekenMilliLitre), "mL")
            }
            val anaMetin = "Eklenecek Sıvı Madde: $hacimStr $birimStr (%$derisim v/v)"
            val adimlar = listOf(
                "Otomatik pipet ile tam $hacimStr $birimStr stok sıvı çekin.",
                "Kaba ekleyip son çözelti hacmini tam $hedefHacimGorunum çizgisine tamamlayın."
            )
            return CozeltiHesapSonucu(anaMetin, adimlar)
        }

        else -> {
            return CozeltiHesapSonucu(
                anaGerekenMetni = "Hedef Miktar: $derisim $birim",
                talimatAdimlari = listOf(
                    "Bu malzeme standart miktar olarak tanımlanmıştır.",
                    "Prosedür için $derisim $birim madde temin edin."
                )
            )
        }
    }
}

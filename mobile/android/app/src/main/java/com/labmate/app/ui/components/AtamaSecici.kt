package com.labmate.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.logic.AssignNormalize

/**
 * Görev "Atanan Kişi" çoklu seçici bileşeni.
 *
 * AlertDialog içinde iç içe AlertDialog veya DropdownMenu açılmasının yol açtığı
 * window-token / focus çökmelerini önlemek için satır içi genişleyebilir panel kullanır.
 *
 * Kayıt sözleşmesi: [secilenler] HER ZAMAN gerçek (ünvanı korunmuş) addır;
 * "Ben" yalnızca görünüm etiketidir ve seçildiğinde yerine `kendiAdim` yazılır (G3).
 *
 * @param adaylar §7.3 `atanabilir_kisiler` payload'ı (kendi adı hariç).
 * @param kendiAdim §7.3 `_kendi_adim` karşılığı; boşsa "Ben" seçeneği gizlenir.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AtamaSecici(
    secilenler: List<String>,
    onDegisiklik: (List<String>) -> Unit,
    adaylar: List<String>,
    kendiAdim: String,
    etiket: String? = "Atanan Kişi",
    modifier: Modifier = Modifier
) {
    var panelAcik by remember { mutableStateOf(false) }
    var yeniKisiMetin by remember { mutableStateOf("") }

    val kendiSecili = kendiAdim.isNotEmpty() && secilenler.any { AssignNormalize.adEslesir(it, kendiAdim) }
    val temizAdaylar = remember(adaylar, kendiAdim) {
        adaylar
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { kendiAdim.isNotEmpty() && AssignNormalize.adEslesir(it, kendiAdim) }
            .distinct()
    }

    fun gorunumAdi(ad: String): String =
        if (kendiAdim.isNotEmpty() && AssignNormalize.adEslesir(ad, kendiAdim)) AssignNormalize.BEN else ad

    fun degistir(ad: String) {
        val varMi = secilenler.any { AssignNormalize.adEslesir(it, ad) }
        onDegisiklik(
            if (varMi) secilenler.filterNot { AssignNormalize.adEslesir(it, ad) }
            else secilenler + ad
        )
    }

    val ozet = secilenler.joinToString(", ") { gorunumAdi(it) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Tıklanabilir Seçim Kutusu
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    panelAcik = !panelAcik
                    if (!panelAcik) yeniKisiMetin = ""
                }
                .semantics {
                    contentDescription = "${etiket ?: "Atanan kişi"}. Seçili: ${ozet.ifEmpty { "yok" }}"
                },
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                1.dp,
                if (panelAcik) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            ),
            color = MaterialTheme.colorScheme.surface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (!etiket.isNullOrBlank()) {
                        Text(
                            text = etiket,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                    }
                    if (secilenler.isEmpty()) {
                        Text(
                            text = "Araştırmacı atamak için dokunun…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    } else {
                        Text(
                            text = ozet,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Icon(
                    imageVector = if (panelAcik) Icons.Rounded.ExpandLess else Icons.Rounded.PersonAdd,
                    contentDescription = if (panelAcik) "Listeyi Kapat" else "Araştırmacı Ata",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Satır İçi Genişleyebilir Çoklu Seçim Paneli (İç içe AlertDialog / DropdownMenu yok)
        AnimatedVisibility(visible = panelAcik) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "Görevi yürütecek ekip üyelerini seçin:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))

                    // 1. "Ben (Oturum Açan)" seçeneği en üstte
                    if (kendiAdim.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (kendiSecili) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { degistir(kendiAdim) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = kendiSecili,
                                    onCheckedChange = { degistir(kendiAdim) }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column {
                                    Text(
                                        AssignNormalize.BEN,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Oturum Açan ($kendiAdim)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // 2. Adaylar listesi
                    temizAdaylar.forEach { ad ->
                        val secili = secilenler.any { AssignNormalize.adEslesir(it, ad) }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (secili) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { degistir(ad) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = secili,
                                    onCheckedChange = { degistir(ad) }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    ad,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (secili) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    // Adaylar dışında daha önce seçilmiş serbest eklenen kişiler varsa
                    val digerSecilenler = secilenler.filterNot { s ->
                        (kendiAdim.isNotEmpty() && AssignNormalize.adEslesir(s, kendiAdim)) ||
                                temizAdaylar.any { AssignNormalize.adEslesir(s, it) }
                    }
                    if (digerSecilenler.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            "Eklenen Diğer Kişiler",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        digerSecilenler.forEach { ozelKisi ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { degistir(ozelKisi) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = true,
                                        onCheckedChange = { degistir(ozelKisi) }
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        ozelKisi,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                    // 3. Mevcut listede olmayan bir isim yazıp ekleme alanı
                    Text(
                        "Listede Olmayan Kişi Ekle",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = yeniKisiMetin,
                            onValueChange = { yeniKisiMetin = it },
                            placeholder = { Text("Ad Soyad / Ünvan", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = MaterialTheme.typography.bodySmall
                        )
                        Button(
                            onClick = {
                                val yeniAd = yeniKisiMetin.trim()
                                if (yeniAd.isNotBlank()) {
                                    if (!secilenler.any { AssignNormalize.adEslesir(it, yeniAd) }) {
                                        onDegisiklik(secilenler + yeniAd)
                                    }
                                    yeniKisiMetin = ""
                                }
                            },
                            enabled = yeniKisiMetin.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("Ekle", fontSize = 12.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (secilenler.isNotEmpty()) {
                            TextButton(onClick = { onDegisiklik(emptyList()) }) {
                                Icon(Icons.Rounded.ClearAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Tümünü Temizle", fontSize = 12.sp)
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }
                        Button(
                            onClick = {
                                panelAcik = false
                                yeniKisiMetin = ""
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Text("Tamam", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Seçilen kişileri dışarıda Chip/Rozet olarak listeleme
        if (secilenler.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                secilenler.forEach { kisi ->
                    val etiketAd = gorunumAdi(kisi)
                    InputChip(
                        selected = true,
                        onClick = { degistir(kisi) },
                        label = { Text(etiketAd, fontSize = 12.sp) },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "$etiketAd kaldır",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { degistir(kisi) }
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Person,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }
        }
    }
}

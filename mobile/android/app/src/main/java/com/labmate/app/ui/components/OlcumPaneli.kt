package com.labmate.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.OlcumKaydi
import com.labmate.app.logic.SetupIcerikMantik

/**
 * Madde 5 — Ölçüm gösterim panelleri (popup/özet ortak).
 *
 * - [OlcumBolumu]: tüp/şişe/kuyucuk popup'ında "Ölçümler" bölümü — her ölçüm adı
 *   için en güncel kayıt; tarih satırına tıklama geçmiş listesini açar.
 * - [OlcumOzetiKarti]: düzenek özetinde hedef → güncel ölçümler satırları.
 */

@Composable
fun OlcumBolumu(
    olcumler: List<OlcumKaydi>,
    modifier: Modifier = Modifier
) {
    var gecmisAd by remember { mutableStateOf<String?>(null) }
    val gunceller = remember(olcumler) { SetupIcerikMantik.enGuncelOlcumler(olcumler) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            "Ölçümler",
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.tertiary,
            style = MaterialTheme.typography.labelSmall
        )
        Spacer(Modifier.height(4.dp))
        if (gunceller.isEmpty()) {
            Text(
                "Henüz ölçüm kaydı yok.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.tertiary
            )
        } else {
            gunceller.forEach { kayit ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { gecmisAd = kayit.ad }
                        .padding(vertical = 2.dp)
                ) {
                    Text(
                        text = listOf(kayit.ad, kayit.deger, kayit.birim)
                            .filter { it.isNotBlank() }
                            .joinToString(" "),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = SetupIcerikMantik.tarihGosterimi(kayit.tarih),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            Text(
                "Geçmiş için tarihe dokunun",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }

    gecmisAd?.let { ad ->
        OlcumGecmisDialog(
            ad = ad,
            kayitlar = SetupIcerikMantik.olcumGecmisi(olcumler, ad),
            onDismiss = { gecmisAd = null }
        )
    }
}

@Composable
private fun OlcumGecmisDialog(
    ad: String,
    kayitlar: List<OlcumKaydi>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$ad Geçmişi", fontWeight = FontWeight.Bold) },
        text = {
            if (kayitlar.isEmpty()) {
                Text("Bu ölçüm için kayıt yok.", color = MaterialTheme.colorScheme.tertiary)
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)
                ) {
                    items(kayitlar) { kayit ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = listOf(kayit.deger, kayit.birim)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" "),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = SetupIcerikMantik.tarihGosterimi(kayit.tarih),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        }
    )
}

/**
 * Düzenek özeti ölçümleri: hedef → "pH 7.2 · OD 0.45" (her ad için en güncel kayıt).
 * Ölçüm yoksa hiç çizilmez (özet sekmesi sade kalır).
 */
@Composable
fun OlcumOzetiKarti(
    olcumlerByHedef: Map<String, List<OlcumKaydi>>,
    modifier: Modifier = Modifier
) {
    if (olcumlerByHedef.isEmpty()) return
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                "Güncel Ölçümler",
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            olcumlerByHedef.forEach { (hedef, kayitlar) ->
                val ozet = SetupIcerikMantik.olcumOzetiSatiri(kayitlar)
                if (ozet.isNotEmpty()) {
                    Text(
                        text = "$hedef — $ozet",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

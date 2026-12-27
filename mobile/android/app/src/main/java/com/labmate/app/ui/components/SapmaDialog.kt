package com.labmate.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.labmate.app.data.ProtokolSapmasi

val KATEGORILER = listOf(
    "SURE" to "⏱ Süre",
    "SICAKLIK" to "🌡 Sıcaklık",
    "MIKTAR" to "🧪 Miktar / Hacim",
    "REAKTIF" to "📦 Reaktif / Lot",
    "CIHAZ" to "⚙ Cihaz / Ekipman",
    "DIGER" to "📝 Diğer"
)

val CIDDIYETLER = listOf(
    "DUSUK" to Triple("Düşük", Color(0xFF4CAF50), Color(0xFFE8F5E9)),
    "ORTA" to Triple("Orta", Color(0xFFFF9800), Color(0xFFFFF3E0)),
    "YUKSEK" to Triple("Yüksek", Color(0xFFE53935), Color(0xFFFFEBEE))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SapmaKayitDialog(
    adimIndex: Int? = null,
    adimMetni: String? = null,
    varsayilanKategori: String = "SURE",
    varsayilanPlanlanan: String? = null,
    varsayilanGerceklesen: String? = null,
    yazar: String = "",
    onDismiss: () -> Unit,
    onKaydet: (ProtokolSapmasi) -> Unit
) {
    var seciliKategori by remember { mutableStateOf(varsayilanKategori) }
    var seciliCiddiyet by remember { mutableStateOf("DUSUK") }
    var planlanan by remember { mutableStateOf(varsayilanPlanlanan ?: "") }
    var gerceklesen by remember { mutableStateOf(varsayilanGerceklesen ?: "") }
    var aciklama by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Protokol Sapması Bildir",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (adimIndex != null) {
                            Text(
                                text = "Adım ${adimIndex + 1}: ${adimMetni?.take(35) ?: ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Kategori Seçimi (Chips)
                Text(
                    text = "Sapma Kategorisi",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KATEGORILER.take(3).forEach { (kod, ad) ->
                        FilterChip(
                            selected = seciliKategori == kod,
                            onClick = { seciliKategori = kod },
                            label = { Text(ad, fontSize = 12.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KATEGORILER.drop(3).forEach { (kod, ad) ->
                        FilterChip(
                            selected = seciliKategori == kod,
                            onClick = { seciliKategori = kod },
                            label = { Text(ad, fontSize = 12.sp) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Ciddiyet Seviyesi
                Text(
                    text = "Etki / Ciddiyet Seviyesi",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CIDDIYETLER.forEach { (kod, data) ->
                        val (etiket, renk, bg) = data
                        val secili = seciliCiddiyet == kod
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (secili) bg else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            border = if (secili) BorderStroke(2.dp, renk) else null,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { seciliCiddiyet = kod }
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = etiket,
                                    fontSize = 13.sp,
                                    fontWeight = if (secili) FontWeight.Bold else FontWeight.Normal,
                                    color = if (secili) renk else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Planlanan vs Gerçekleşen
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = planlanan,
                        onValueChange = { planlanan = it },
                        label = { Text("Planlanan", fontSize = 12.sp) },
                        placeholder = { Text("örn. 37°C / 15 dk", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = gerceklesen,
                        onValueChange = { gerceklesen = it },
                        label = { Text("Gerçekleşen", fontSize = 12.sp) },
                        placeholder = { Text("örn. 42°C / 23 dk", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Açıklama & Alınan Önlem
                OutlinedTextField(
                    value = aciklama,
                    onValueChange = { aciklama = it },
                    label = { Text("Açıklama / Alınan Önlem *", fontSize = 13.sp) },
                    placeholder = { Text("Örn: Su banyosu sıcaklığı hedeflenenden yüksekti, buz takviyesi yapılarak dengelendi.", fontSize = 12.sp) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 90.dp),
                    maxLines = 4
                )

                Spacer(modifier = Modifier.height(20.dp))

                // Butonlar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("İptal")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val sapma = ProtokolSapmasi(
                                adimIndex = adimIndex,
                                adimMetni = adimMetni,
                                kategori = seciliKategori,
                                planlanan = planlanan.ifBlank { null },
                                gerceklesen = gerceklesen.ifBlank { null },
                                aciklama = aciklama,
                                ciddiyet = seciliCiddiyet,
                                yazar = yazar
                            )
                            onKaydet(sapma)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sapmayı Kaydet", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

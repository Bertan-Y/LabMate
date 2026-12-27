package com.labmate.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.logic.DriveSyncResult
import com.labmate.app.ui.viewmodel.DriveSyncUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val DriveWarningColor = Color(0xFFF59E0B)

internal fun driveOzetMetni(sonuc: DriveSyncResult): String {
    if (sonuc.cekilen == 0 && sonuc.yuklenen == 0) return "Drive güncel"
    val parcalar = buildList {
        if (sonuc.cekilen > 0) add("${sonuc.cekilen} çekildi")
        if (sonuc.yuklenen > 0) add("${sonuc.yuklenen} yüklendi")
    }
    return "Drive: " + parcalar.joinToString(" · ")
}

internal fun driveOzetSatiriMetni(sonuc: DriveSyncResult): String {
    val ozet = driveOzetMetni(sonuc)
    val ekler = buildList {
        if (sonuc.hatalar.isNotEmpty()) add("${sonuc.hatalar.size} hata")
        if (sonuc.uyarilar.isNotEmpty()) add("${sonuc.uyarilar.size} uyarı")
    }
    return if (ekler.isEmpty()) ozet else "$ozet · ${ekler.joinToString(" · ")}"
}

internal fun driveUyariMetni(sonuc: DriveSyncResult): String? = when {
    sonuc.hatalar.isNotEmpty() -> {
        val artan = sonuc.hatalar.size - 1
        if (artan > 0) "${sonuc.hatalar.first()} (+$artan)" else sonuc.hatalar.first()
    }
    sonuc.atlanan > 0 -> "${sonuc.atlanan} dosya atlandı"
    else -> null
}

internal fun driveUyariBilgiMetni(sonuc: DriveSyncResult): String? =
    sonuc.uyarilar.takeIf { it.isNotEmpty() }?.joinToString(" · ")

internal fun driveHataYokMetni(sonuc: DriveSyncResult): String =
    if (sonuc.uyarilar.isEmpty()) "Hata yok" else "Hata yok · Uyarılar var"

internal fun driveSatirBandiMetni(sonuc: DriveSyncResult): String? =
    driveUyariMetni(sonuc) ?: driveUyariBilgiMetni(sonuc)

internal fun driveSaatMetni(zaman: Long): String =
    SimpleDateFormat("HH:mm", Locale.forLanguageTag("tr-TR")).format(Date(zaman))

@Composable
internal fun DriveSyncDetayDialog(
    sonuc: DriveSyncResult,
    onDismiss: () -> Unit,
    zaman: Long? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (zaman != null) {
                    "Drive senkron sonucu · ${driveSaatMetni(zaman)}"
                } else {
                    "Drive senkron sonucu"
                },
                fontWeight = FontWeight.Bold,
            )
        },
        text = { DriveDetayGovde(sonuc) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        },
    )
}

@Composable
private fun DriveDetayGovde(sonuc: DriveSyncResult) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            DriveSayac("Çekilen", sonuc.cekilen, Modifier.weight(1f), MaterialTheme.colorScheme.primary)
            DriveSayac("Yüklendi", sonuc.yuklenen, Modifier.weight(1f), MaterialTheme.colorScheme.primary)
            DriveSayac(
                "Atlandı",
                sonuc.atlanan,
                Modifier.weight(1f),
                if (sonuc.atlanan > 0) DriveWarningColor else MaterialTheme.colorScheme.primary,
            )
            DriveSayac(
                "Uyarı",
                sonuc.uyarilar.size,
                Modifier.weight(1f),
                if (sonuc.uyarilar.isNotEmpty()) DriveWarningColor else MaterialTheme.colorScheme.primary,
            )
        }

        if (sonuc.hatalar.isNotEmpty()) {
            DriveBolumBasligi("Hatalar (${sonuc.hatalar.size})", MaterialTheme.colorScheme.error)
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    sonuc.hatalar.forEachIndexed { index, hata ->
                        Text(
                            text = "${index + 1}. $hata",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        } else {
            Text(
                text = driveHataYokMetni(sonuc),
                fontSize = 13.sp,
                color = if (sonuc.uyarilar.isEmpty()) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    DriveWarningColor
                },
            )
        }

        if (sonuc.uyarilar.isNotEmpty()) {
            DriveBolumBasligi("Uyarılar (${sonuc.uyarilar.size})", DriveWarningColor)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 160.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                sonuc.uyarilar.forEachIndexed { index, uyari ->
                    Text(
                        text = "${index + 1}. $uyari",
                        fontSize = 13.sp,
                        color = DriveWarningColor,
                    )
                }
            }
        }

        if (sonuc.cekilenPidler.isNotEmpty() || sonuc.yuklenenPidler.isNotEmpty()) {
            DriveBolumBasligi("Proje kimlikleri", MaterialTheme.colorScheme.tertiary)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (sonuc.cekilenPidler.isNotEmpty()) {
                    Text(
                        text = "Çekilen: " + sonuc.cekilenPidler.joinToString(", "),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (sonuc.yuklenenPidler.isNotEmpty()) {
                    Text(
                        text = "Yüklenen: " + sonuc.yuklenenPidler.joinToString(", "),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveSayac(
    etiket: String,
    deger: Int,
    modifier: Modifier = Modifier,
    degerRengi: Color = MaterialTheme.colorScheme.primary,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = deger.toString(),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = degerRengi,
        )
        Text(
            text = etiket,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
}

@Composable
private fun DriveBolumBasligi(metin: String, renk: Color) {
    Text(
        text = metin,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = renk,
    )
}

@Composable
internal fun DriveSyncStatusRow(
    state: DriveSyncUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zaman = state.sonZaman
    val sonuc = if (zaman != null) state.sonuc else null
    var detayAcik by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                enabled = sonuc != null,
                onClickLabel = "Drive senkron detayını göster",
                role = Role.Button,
            ) { detayAcik = true },
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state.calisiyor) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Drive senkronize ediliyor…",
                color = MaterialTheme.colorScheme.tertiary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Text(
                text = if (sonuc != null) driveOzetSatiriMetni(sonuc) else "Drive",
                color = MaterialTheme.colorScheme.tertiary,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val bant = sonuc?.let { driveSatirBandiMetni(it) }
            if (bant != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = DriveWarningColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = bant,
                    color = DriveWarningColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            if (zaman != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = driveSaatMetni(zaman),
                    color = MaterialTheme.colorScheme.tertiary,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
        IconButton(
            onClick = onRefresh,
            enabled = !state.calisiyor
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "Drive'ı yenile",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    if (detayAcik && sonuc != null) {
        DriveSyncDetayDialog(
            sonuc = sonuc,
            onDismiss = { detayAcik = false },
            zaman = zaman,
        )
    }
}

package com.labmate.app.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.labmate.app.logic.HesapMotoru

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HesapSihirbaziDialog(
    varsayilanReaksiyonSayisi: Int = 10,
    onDismiss: () -> Unit,
    onLabDefterineEkle: (String) -> Unit,
    onProsedureAdimEkle: ((String, String, String) -> Unit)? = null // Ad, Miktar, Birim
) {
    var seciliTab by remember { mutableStateOf(0) } // 0: C1V1, 1: MasterMix, 2: Molarite

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.85f)
                .padding(vertical = 16.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Başlık
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Calculate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Lab Hesap Sihirbazı",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat")
                    }
                }

                TabRow(selectedTabIndex = seciliTab) {
                    Tab(
                        selected = seciliTab == 0,
                        onClick = { seciliTab = 0 },
                        text = { Text("C₁V₁ = C₂V₂", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    Tab(
                        selected = seciliTab == 1,
                        onClick = { seciliTab = 1 },
                        text = { Text("MasterMix", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                    Tab(
                        selected = seciliTab == 2,
                        onClick = { seciliTab = 2 },
                        text = { Text("Kütle / Molarite", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(16.dp)
                ) {
                    when (seciliTab) {
                        0 -> SeyreltmeTab(onLabDefterineEkle, onProsedureAdimEkle)
                        1 -> MasterMixTab(varsayilanReaksiyonSayisi, onLabDefterineEkle)
                        2 -> MolariteKutleTab(onLabDefterineEkle)
                    }
                }
            }
        }
    }
}

// ── 1. SEYRELTME TABI ────────────────────────────────────────────────────────

@Composable
private fun SeyreltmeTab(
    onLabDefterineEkle: (String) -> Unit,
    onProsedureAdimEkle: ((String, String, String) -> Unit)?
) {
    var c1Text by remember { mutableStateOf("") }
    var c1Birim by remember { mutableStateOf(HesapMotoru.DerisimBirimi.M) }

    var v1Text by remember { mutableStateOf("") }
    var v1Birim by remember { mutableStateOf(HesapMotoru.HacimBirimi.ML) }

    var c2Text by remember { mutableStateOf("") }
    var c2Birim by remember { mutableStateOf(HesapMotoru.DerisimBirimi.MM) }

    var v2Text by remember { mutableStateOf("") }
    var v2Birim by remember { mutableStateOf(HesapMotoru.HacimBirimi.ML) }

    var sonuc by remember { mutableStateOf<HesapMotoru.SeyreltmeSonucu?>(null) }
    var hata by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Hesaplamak istediğiniz tek alanı boş bırakın (örn. V1), diğer 3 değeri doldurun.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // C1
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = c1Text,
                onValueChange = { c1Text = it; hata = null },
                label = { Text("Stok Derişim (C₁)") },
                placeholder = { Text("Boş bırakılabilir (Hesaplanacaksa)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            BirimSecici(
                secili = c1Birim.simge,
                secenekler = listOf("M", "mM", "µM", "nM", "%", "X"),
                onSecim = { simge ->
                    c1Birim = HesapMotoru.DerisimBirimi.values().first { it.simge == simge }
                }
            )
        }

        // V1
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = v1Text,
                onValueChange = { v1Text = it; hata = null },
                label = { Text("Alınacak Stok Hacim (V₁)") },
                placeholder = { Text("Boş bırakılabilir") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            BirimSecici(
                secili = v1Birim.simge,
                secenekler = listOf("L", "mL", "µL"),
                onSecim = { simge ->
                    v1Birim = HesapMotoru.HacimBirimi.values().first { it.simge == simge }
                }
            )
        }

        // C2
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = c2Text,
                onValueChange = { c2Text = it; hata = null },
                label = { Text("Hedef Derişim (C₂)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            BirimSecici(
                secili = c2Birim.simge,
                secenekler = listOf("M", "mM", "µM", "nM", "%", "X"),
                onSecim = { simge ->
                    c2Birim = HesapMotoru.DerisimBirimi.values().first { it.simge == simge }
                }
            )
        }

        // V2
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = v2Text,
                onValueChange = { v2Text = it; hata = null },
                label = { Text("Hedef Toplam Hacim (V₂)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            BirimSecici(
                secili = v2Birim.simge,
                secenekler = listOf("L", "mL", "µL"),
                onSecim = { simge ->
                    v2Birim = HesapMotoru.HacimBirimi.values().first { it.simge == simge }
                }
            )
        }

        Button(
            onClick = {
                try {
                    hata = null
                    val c1Val = c1Text.toDoubleOrNull()
                    val v1Val = v1Text.toDoubleOrNull()
                    val c2Val = c2Text.toDoubleOrNull()
                    val v2Val = v2Text.toDoubleOrNull()

                    val nullCount = listOf(c1Val, v1Val, c2Val, v2Val).count { it == null }
                    if (nullCount != 1) {
                        hata = "Lütfen tam olarak 1 alanı boş bırakın (hesaplanacak alan)."
                        return@Button
                    }

                    sonuc = HesapMotoru.hesaplaSeyreltme(
                        c1 = c1Val, c1Birim = c1Birim,
                        v1 = v1Val, v1Birim = v1Birim,
                        c2 = c2Val, c2Birim = c2Birim,
                        v2 = v2Val, v2Birim = v2Birim
                    )
                } catch (e: Exception) {
                    hata = e.message ?: "Hesaplama hatası."
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Rounded.Calculate, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Hesapla", fontWeight = FontWeight.Bold)
        }

        hata?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        sonuc?.let { res ->
            val hesaplananBaslik = when (res.hesaplananParametre) {
                "C1" -> "Hesaplanan Stok Derişimi (C₁): ${res.c1} ${res.c1Birim.simge}"
                "V1" -> "Hesaplanan Stok Hacmi (V₁): ${res.v1} ${res.v1Birim.simge}"
                "C2" -> "Hesaplanan Hedef Derişim (C₂): ${res.c2} ${res.c2Birim.simge}"
                "V2" -> "Hesaplanan Toplam Hacim (V₂): ${res.v2} ${res.v2Birim.simge}"
                else -> "Seyreltme Reçetesi"
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                hesaplananBaslik,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 13.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(res.aciklamaMetni, style = MaterialTheme.typography.bodyMedium)

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val not = "### 🧪 Seyreltme Hesabı (C₁V₁ = C₂V₂)\n" +
                                        "- **Stok (C₁):** ${res.c1} ${res.c1Birim.simge}\n" +
                                        "- **Alınacak Stok (V₁):** ${res.v1} ${res.v1Birim.simge}\n" +
                                        "- **Hedef Derişim (C₂):** ${res.c2} ${res.c2Birim.simge}\n" +
                                        "- **Hedef Hacim (V₂):** ${res.v2} ${res.v2Birim.simge}\n" +
                                        "- **Çözücü (Buffer/Su):** ${res.cozenHacim} ${res.cozenHacimBirim.simge}\n\n" +
                                        "📌 *${res.aciklamaMetni}*"
                                onLabDefterineEkle(not)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Deftere Not Ekle", fontSize = 12.sp)
                        }

                        if (onProsedureAdimEkle != null) {
                            Button(
                                onClick = {
                                    onProsedureAdimEkle(
                                        "Stok Çözelti (${res.c1} ${res.c1Birim.simge})",
                                        "${res.v1}",
                                        res.v1Birim.simge
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Prosedüre Ekle", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── 2. MASTERMIX TABI ────────────────────────────────────────────────────────

@Composable
private fun MasterMixTab(
    varsayilanReaksiyon: Int,
    onLabDefterineEkle: (String) -> Unit
) {
    var rxnCountText by remember { mutableStateOf(varsayilanReaksiyon.toString()) }
    var overageText by remember { mutableStateOf("10") }
    var targetVolumeText by remember { mutableStateOf("20") }

    val bilesenler = remember {
        mutableStateListOf(
            HesapMotoru.MasterMixBilesen(ad = "2X MasterMix / Buffer", birimHacimUl = 10.0),
            HesapMotoru.MasterMixBilesen(ad = "Forward Primer (10 µM)", birimHacimUl = 0.8),
            HesapMotoru.MasterMixBilesen(ad = "Reverse Primer (10 µM)", birimHacimUl = 0.8),
            HesapMotoru.MasterMixBilesen(ad = "Probe (10 µM)", birimHacimUl = 0.4)
        )
    }

    var yeniBilesenAd by remember { mutableStateOf("") }
    var yeniBilesenHacim by remember { mutableStateOf("") }

    val rxn = rxnCountText.toIntOrNull() ?: 1
    val overage = overageText.toDoubleOrNull() ?: 0.0
    val targetVol = targetVolumeText.toDoubleOrNull() ?: 20.0

    val sonuc = remember(rxn, overage, targetVol, bilesenler.toList()) {
        HesapMotoru.hesaplaMasterMix(
            reaksiyonSayisi = rxn,
            overageYuzde = overage,
            hedefTekReaksiyonHacmiUl = targetVol,
            bilesenler = bilesenler
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = rxnCountText,
                onValueChange = { rxnCountText = it },
                label = { Text("Reaksiyon (N)", maxLines = 1, softWrap = false) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            OutlinedTextField(
                value = overageText,
                onValueChange = { overageText = it },
                label = { Text("Hata Payı (%)", maxLines = 1, softWrap = false) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            OutlinedTextField(
                value = targetVolumeText,
                onValueChange = { targetVolumeText = it },
                label = { Text("1 Rxn (µL)", maxLines = 1, softWrap = false) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
                singleLine = true
            )
        }

        Text(
            "Efektif Reaksiyon Sayısı: ${String.format(java.util.Locale.US, "%.1f", sonuc.efektifReaksiyon)} " +
                    "| Toplam Batch Hacmi: ${String.format(java.util.Locale.US, "%.1f", sonuc.toplamBatchHacmiUl)} µL",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        Divider()

        Text("Reaktifler (1 Reaksiyon İçin Hacimler)", fontWeight = FontWeight.SemiBold)

        bilesenler.forEachIndexed { idx, b ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(b.ad, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Text("1 rxn: ${b.birimHacimUl} µL ➔ Toplam: ${String.format(java.util.Locale.US, "%.1f", b.birimHacimUl * sonuc.efektifReaksiyon)} µL", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { bilesenler.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Sil", tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        // Su / Tamamlama
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("💧 Nuclease-free Su (dH₂O)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
                Text("1 rxn: ${String.format(java.util.Locale.US, "%.1f", sonuc.suHacmiUl)} µL ➔ Toplam: ${String.format(java.util.Locale.US, "%.1f", sonuc.toplamSuHacmiUl)} µL", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
        }

        // Yeni bileşen ekleme
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = yeniBilesenAd,
                onValueChange = { yeniBilesenAd = it },
                placeholder = { Text("Yeni reaktif adı", fontSize = 12.sp) },
                modifier = Modifier.weight(1.5f),
                singleLine = true
            )
            OutlinedTextField(
                value = yeniBilesenHacim,
                onValueChange = { yeniBilesenHacim = it },
                placeholder = { Text("1x µL", fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(0.9f),
                singleLine = true
            )
            IconButton(
                onClick = {
                    val hacim = yeniBilesenHacim.toDoubleOrNull()
                    if (yeniBilesenAd.isNotBlank() && hacim != null && hacim > 0) {
                        bilesenler.add(HesapMotoru.MasterMixBilesen(ad = yeniBilesenAd.trim(), birimHacimUl = hacim))
                        yeniBilesenAd = ""
                        yeniBilesenHacim = ""
                    }
                }
            ) {
                Icon(Icons.Rounded.AddCircle, contentDescription = "Ekle", tint = MaterialTheme.colorScheme.primary)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = {
                val sb = StringBuilder()
                sb.append("### 🧬 PCR / qPCR MasterMix Reçetesi\n")
                sb.append("- **Reaksiyon Sayısı (N):** $rxn (Hata payı: %$overage ➔ ${String.format(java.util.Locale.US, "%.1f", sonuc.efektifReaksiyon)} rxn)\n")
                sb.append("- **1 Reaksiyon Hacmi:** $targetVol µL\n")
                sb.append("- **Toplam Batch Hacmi:** ${String.format(java.util.Locale.US, "%.1f", sonuc.toplamBatchHacmiUl)} µL\n\n")
                sb.append("| Reaktif | 1 Rxn (µL) | Toplam Hazırlanacak (µL) |\n")
                sb.append("| :--- | :---: | :---: |\n")
                sonuc.bilesenHacimleri.forEach { (ad, top) ->
                    val birim = bilesenler.find { it.ad == ad }?.birimHacimUl ?: 0.0
                    sb.append("| $ad | $birim | ${String.format(java.util.Locale.US, "%.1f", top)} |\n")
                }
                sb.append("| **Nuclease-free Su (dH₂O)** | **${String.format(java.util.Locale.US, "%.1f", sonuc.suHacmiUl)}** | **${String.format(java.util.Locale.US, "%.1f", sonuc.toplamSuHacmiUl)}** |\n")
                onLabDefterineEkle(sb.toString())
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Rounded.PostAdd, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Reçeteyi Deney Defterine Ekle", fontWeight = FontWeight.Bold)
        }
    }
}

// ── 3. MOLARİTE / KÜTLE TABI ────────────────────────────────────────────────

@Composable
private fun MolariteKutleTab(
    onLabDefterineEkle: (String) -> Unit
) {
    var molariteText by remember { mutableStateOf("") }
    var hacimText by remember { mutableStateOf("") }
    var mwText by remember { mutableStateOf("") }
    var sonucGram by remember { mutableStateOf<Double?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Hedeflenen derişim ve hacim için gereken katı madde kütlesi (m = M × V × MW)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = molariteText,
            onValueChange = { molariteText = it; sonucGram = null },
            label = { Text("Hedef Derişim (Molar - mol/L)") },
            placeholder = { Text("örn. 0.5") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = hacimText,
            onValueChange = { hacimText = it; sonucGram = null },
            label = { Text("Hedef Çözelti Hacmi (mL)") },
            placeholder = { Text("örn. 500") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = mwText,
            onValueChange = { mwText = it; sonucGram = null },
            label = { Text("Molekül Ağırlığı - MW (g/mol)") },
            placeholder = { Text("örn. 58.44 (NaCl için)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Button(
            onClick = {
                val m = molariteText.toDoubleOrNull()
                val v = hacimText.toDoubleOrNull()
                val mw = mwText.toDoubleOrNull()
                if (m != null && v != null && mw != null && m > 0 && v > 0 && mw > 0) {
                    sonucGram = HesapMotoru.hesaplaKutle(m, v, mw)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Rounded.Scale, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Tartılacak Kütleyi Hesapla", fontWeight = FontWeight.Bold)
        }

        sonucGram?.let { g ->
            val mg = g * 1000.0
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Tartım Sonucu", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "${String.format(java.util.Locale.US, "%.3f", g)} gram (${String.format(java.util.Locale.US, "%.1f", mg)} mg)",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Hassas terazide ${String.format(java.util.Locale.US, "%.3f", g)} g tartıp, " +
                                "çözücü ile $hacimText mL'ye tamamlayın.",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            val not = "### ⚖️ Molarite & Kütle Tartım Notu\n" +
                                    "- **Hedef Derişim:** $molariteText M\n" +
                                    "- **Hedef Hacim:** $hacimText mL\n" +
                                    "- **Molekül Ağırlığı (MW):** $mwText g/mol\n" +
                                    "- **Tartılacak Kütle:** **${String.format(java.util.Locale.US, "%.3f", g)} g**\n\n" +
                                    "📌 *${String.format(java.util.Locale.US, "%.3f", g)} g kimyasal tartılıp çözücü ile $hacimText mL hacme tamamlandı.*"
                            onLabDefterineEkle(not)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Deftere Not Olarak Ekle")
                    }
                }
            }
        }
    }
}

// ── BİRİM AÇILIR MENÜSÜ ──────────────────────────────────────────────────────

@Composable
private fun BirimSecici(
    secili: String,
    secenekler: List<String>,
    onSecim: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        ) {
            TextButton(onClick = { expanded = true }) {
                Text(secili, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
            }
        }

        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            secenekler.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt) },
                    onClick = {
                        onSecim(opt)
                        expanded = false
                    }
                )
            }
        }
    }
}

package com.labmate.app.ui.components

import android.media.RingtoneManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.OlcumKaydi
import com.labmate.app.data.Procedure
import com.labmate.app.logic.AdimYazimMantik
import com.labmate.app.logic.SetupIcerikMantik
import kotlin.math.roundToInt

/**
 * Faz 26 / Madde 4-5 — Otonom yürütücü.
 *
 * - Ekleme (`ADD_SUBSTANCE`): çoklu hedef (tüp/şişe/kuyu) seçim paneli; "Tamamla"
 *   seçili TÜM hedeflere entry yazar ([onEntryYaz] → repository.addWellEntry).
 * - Ölçüm (`MEASUREMENT`): önce çoklu hedef seçimi, sonra hedef başına kısayol
 *   girişi (pH/Sıcaklık/Tuzluluk/Oksijen/OD + Serbest); her kısayol bir
 *   [OlcumKaydi] üretir ([onOlcumYaz] → repository.olcumEkle). Tüm hedefler
 *   işlenince adım otomatik tamamlanır.
 * - Tamamlama kalıcı yazımı bekler; başarısızsa adım ilerlemez, hata görünür.
 * - Bekleme (`WAIT`) ve eylem (`ACTION`) adımlarının akışı değişmez.
 */
@Composable
fun FloatingProcedureExecutor(
    offset: Offset,
    onOffsetChange: (Offset) -> Unit,
    procedures: List<Procedure>,
    activeProcedure: Procedure?,
    onProcedureSelect: (Procedure) -> Unit,
    currentStepIdx: Int,
    onNextStep: () -> Unit,
    onClose: () -> Unit,
    hedefler: List<AdimYazimMantik.YurutucuHedef> = emptyList(),
    onEntryYaz: suspend (hedefKimlikler: List<String>, olcumDeger: String?, olcumBirim: String?) -> Boolean = { _, _, _ -> false },
    onOlcumYaz: suspend (kayit: OlcumKaydi) -> Boolean = { false }
) {
    val context = LocalContext.current
    val yurutucuScope = rememberCoroutineScope()
    var isTimerRunning by remember { mutableStateOf(false) }
    var timeRemaining by remember { mutableStateOf(0) }
    var timerEndTimeMillis by remember { mutableStateOf<Long?>(null) }
    val executorTimerId = remember(activeProcedure?.id, currentStepIdx) {
        "fpe_${activeProcedure?.id ?: "none"}_$currentStepIdx"
    }
    // Madde 4-5 — adım başına sıfırlanan seçim/yazım durumu:
    var secilenHedefKimlikler by remember { mutableStateOf(setOf<String>()) }
    var olcumDeger by remember { mutableStateOf("") }
    var olcumBirim by remember { mutableStateOf("") }
    var yazimHatasi by remember { mutableStateOf<String?>(null) }
    var yaziliyor by remember { mutableStateOf(false) }
    // Madde 5 — ölçüm akışı:
    var olcumGirisAsamasi by remember { mutableStateOf(false) }
    var buAdimOlcumleri by remember { mutableStateOf(mapOf<String, List<OlcumKaydi>>()) }
    var islenenOlcumHedefleri by remember { mutableStateOf(setOf<String>()) }
    var hedefDegerler by remember { mutableStateOf(mapOf<String, String>()) }
    var olcumYaziliyor by remember { mutableStateOf(false) }
    var adimTamamlandi by remember { mutableStateOf(false) }
    var serbestHedef by remember { mutableStateOf<String?>(null) }
    var serbestAd by remember { mutableStateOf("") }
    var serbestDeger by remember { mutableStateOf("") }
    var serbestBirim by remember { mutableStateOf("") }

    LaunchedEffect(currentStepIdx, activeProcedure) {
        val step = activeProcedure?.protocolSteps?.getOrNull(currentStepIdx)
        if (step?.type == "WAIT") {
            timeRemaining = step.durationSeconds ?: 0
        }
        isTimerRunning = false
        timerEndTimeMillis = null
        // Madde 4-5 — yeni adıma geçince seçim/ölçüm durumları sıfırlanır:
        secilenHedefKimlikler = emptySet()
        olcumDeger = step?.measuredValue?.trim().orEmpty()
        olcumBirim = step?.unit?.trim().orEmpty()
        yazimHatasi = null
        yaziliyor = false
        olcumGirisAsamasi = false
        buAdimOlcumleri = emptyMap()
        islenenOlcumHedefleri = emptySet()
        hedefDegerler = emptyMap()
        olcumYaziliyor = false
        adimTamamlandi = false
        serbestHedef = null
    }

    /** Ekleme adımı tamamlama: seçili TÜM hedeflere tek yazım ([onEntryYaz]). */
    fun eklemeTamamla() {
        if (yaziliyor) return
        val secim = secilenHedefKimlikler.toList()
        if (secim.isEmpty()) {
            yazimHatasi = "Eklenecek tüp/kuyu seçin."
            return
        }
        yazimHatasi = null
        yaziliyor = true
        yurutucuScope.launch {
            val basarili = onEntryYaz(secim, olcumDeger, olcumBirim)
            yaziliyor = false
            if (basarili) onNextStep() else yazimHatasi = "Kayıt başarısız oldu. Tekrar deneyin."
        }
    }

    /** Ölçüm kaydı: geçerliyse [onOlcumYaz] ile kalıcı yazılır; hedef "işlendi" sayılır. */
    fun olcumKaydet(hedefKimlik: String, ad: String, degerMetni: String, birim: String) {
        if (olcumYaziliyor || adimTamamlandi) return
        val temizAd = ad.trim()
        val temizDeger = degerMetni.trim()
        when {
            temizAd.isEmpty() -> { yazimHatasi = "Ölçüm adı boş olamaz."; return }
            !AdimYazimMantik.olcumDegerGecerliMi(temizDeger) -> {
                yazimHatasi = "Değer alanına geçerli bir sayı girin (örn. 25 veya 3,5)."
                return
            }
        }
        yazimHatasi = null
        olcumYaziliyor = true
        val kayit = SetupIcerikMantik.olcumOlustur(
            hedef = hedefKimlik,
            ad = temizAd,
            deger = temizDeger,
            birim = birim.trim(),
            prosedurId = activeProcedure?.id,
            adim = currentStepIdx
        )
        yurutucuScope.launch {
            val basarili = onOlcumYaz(kayit)
            olcumYaziliyor = false
            if (basarili) {
                buAdimOlcumleri = buAdimOlcumleri + (hedefKimlik to (buAdimOlcumleri[hedefKimlik].orEmpty() + kayit))
                islenenOlcumHedefleri = islenenOlcumHedefleri + hedefKimlik
            } else {
                yazimHatasi = "Ölçüm kaydı başarısız oldu. Tekrar deneyin."
            }
        }
    }

    // Tüm seçili hedefler işlendi → ölçüm adımı otomatik tamamlanır.
    LaunchedEffect(islenenOlcumHedefleri, olcumGirisAsamasi) {
        if (olcumGirisAsamasi &&
            secilenHedefKimlikler.isNotEmpty() &&
            secilenHedefKimlikler.all { it in islenenOlcumHedefleri } &&
            !adimTamamlandi
        ) {
            adimTamamlandi = true
            onNextStep()
        }
    }

    DisposableEffect(executorTimerId) {
        onDispose {
            com.labmate.app.logic.receiver.TimerAlarmHelper.cancelTimerAlarm(context, executorTimerId)
        }
    }

    LaunchedEffect(isTimerRunning, executorTimerId) {
        if (isTimerRunning) {
            val targetEnd = timerEndTimeMillis ?: (System.currentTimeMillis() + timeRemaining * 1000L).also {
                timerEndTimeMillis = it
            }
            val activeStep = activeProcedure?.protocolSteps?.getOrNull(currentStepIdx)
            val alarmLabel = activeStep?.description?.trim()?.takeIf { it.isNotEmpty() }
                ?: activeProcedure?.ad?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Bekleme Adımı"
            com.labmate.app.logic.TimerStore.clearTimerHandled(context, executorTimerId)
            com.labmate.app.logic.receiver.TimerAlarmHelper.scheduleTimerAlarm(
                context = context,
                timerId = executorTimerId,
                label = alarmLabel,
                triggerAtMillis = targetEnd,
                procedureIndex = null,
                stepIndex = currentStepIdx
            )
            while (isTimerRunning) {
                val remaining = ((targetEnd - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                timeRemaining = remaining.toInt()
                if (System.currentTimeMillis() >= targetEnd) {
                    timeRemaining = 0
                    break
                }
                delay(250L)
            }
            if (timeRemaining <= 0) {
                isTimerRunning = false
                timerEndTimeMillis = null
                com.labmate.app.logic.receiver.TimerAlarmHelper.cancelTimerAlarm(context, executorTimerId)
                if (!com.labmate.app.logic.TimerStore.isTimerHandled(context, executorTimerId)) {
                    com.labmate.app.logic.TimerStore.markTimerHandled(context, executorTimerId)
                    com.labmate.app.logic.receiver.AlarmService.startAlarm(
                        context = context,
                        timerId = executorTimerId,
                        timerLabel = alarmLabel,
                        stepIndex = currentStepIdx
                    )
                }
            }
        } else {
            timerEndTimeMillis = null
            com.labmate.app.logic.receiver.TimerAlarmHelper.cancelTimerAlarm(context, executorTimerId)
        }
    }

    val currentOffset by rememberUpdatedState(offset)
    val currentOnOffsetChange by rememberUpdatedState(onOffsetChange)

    Box(
        modifier = Modifier
            .offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }
            .shadow(12.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .width(320.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    currentOnOffsetChange(
                        Offset(
                            currentOffset.x + dragAmount.x,
                            currentOffset.y + dragAmount.y
                        )
                    )
                }
            }
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.DragIndicator,
                        contentDescription = "Taşı",
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    Icon(Icons.Rounded.PlayCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Otonom Yürütücü", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Kapat", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Divider(modifier = Modifier.padding(vertical = 12.dp))

            if (activeProcedure == null) {
                Text("Çalıştırılacak Prosedürü Seçin:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.height(8.dp))
                if (procedures.isEmpty()) {
                    Text("Bu deneye bağlı prosedür yok.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                } else {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Prosedür Seçin")
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            procedures.forEach { proc ->
                                DropdownMenuItem(
                                    text = { Text(proc.ad) },
                                    onClick = {
                                        onProcedureSelect(proc)
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                val steps = activeProcedure.protocolSteps
                if (steps.isEmpty()) {
                    Text("Bu prosedürün tanımlı adımı yok.", fontSize = 12.sp)
                    Button(onClick = onClose, modifier = Modifier.padding(top = 8.dp).fillMaxWidth()) { Text("Kapat") }
                } else if (currentStepIdx >= steps.size) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF00BFA5), modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Prosedür Tamamlandı!", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = onClose) { Text("Kapat") }
                    }
                } else {
                    val step = steps[currentStepIdx]
                    val adimArkaPlan = adimArkaplanRenk(step.type, step.durationSeconds)
                    val adimVurgu = adimVurguRengi(step.type, step.durationSeconds)
                    Text("Adım ${currentStepIdx + 1} / ${steps.size}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))

                    Card(
                        colors = CardDefaults.cardColors(containerColor = adimArkaPlan),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
                            if (step.type == "ACTION") {
                                Text(step.action, fontWeight = FontWeight.Bold, color = adimMetinRengi(step.type))
                            } else if (step.type == "WAIT") {
                                Text("Bekleme Adımı", fontWeight = FontWeight.Bold, color = adimVurgu)
                                Spacer(Modifier.height(4.dp))
                                Text(step.description, fontSize = 13.sp, color = adimMetinRengi(step.type))
                                Spacer(Modifier.height(8.dp))

                                val minutes = timeRemaining / 60
                                val seconds = timeRemaining % 60
                                val timeText = String.format("%02d:%02d", minutes, seconds)

                                Text(
                                    text = timeText,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 28.sp,
                                    color = adimVurgu,
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                )
                            } else if (step.type == "MEASUREMENT") {
                                Text("Ölçüm Adımı", fontWeight = FontWeight.Bold, color = adimVurgu)
                                Spacer(Modifier.height(4.dp))
                                Text(step.description, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = adimMetinRengi(step.type))
                                val deger = step.measuredValue?.trim().orEmpty()
                                val birim = step.unit?.trim().orEmpty()
                                if (deger.isNotEmpty() || birim.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = listOf(deger, birim).filter { it.isNotEmpty() }.joinToString(" "),
                                        fontSize = 13.sp,
                                        color = adimMetinRengi(step.type)
                                    )
                                }
                            } else if (step.type == "ADD_SUBSTANCE") {
                                Text("Otonom Ekleme", color = Color(0xFF1D9E75), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("Madde: ${step.substanceName ?: ""}", fontWeight = FontWeight.Bold, color = adimMetinRengi(step.type))
                                Text("Miktar: ${step.amount ?: ""}", fontSize = 12.sp, color = adimMetinRengi(step.type))
                                Text("Tip: ${step.substanceType?.displayName ?: ""}", fontSize = 12.sp, color = adimMetinRengi(step.type))
                                if (step.description.isNotBlank()) {
                                    Text("Talimat: ${step.description}", fontSize = 12.sp, color = adimMetinRengi(step.type))
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    if (AdimYazimMantik.secimZorunluMu(step.type)) {
                        if (hedefler.isEmpty()) {
                            Text(
                                "Bu düzeneğe bağlı tüp/şişe/kuyu bulunamadı. Düzenekli bir dosyada çalıştırın.",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 11.sp,
                                lineHeight = 14.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
                                Text("Hedef Yok")
                            }
                        } else {
                            val olcumMu = AdimYazimMantik.olcumAdimiMi(step.type)

                            if (!olcumMu || !olcumGirisAsamasi) {
                                // ── Faz 1: çoklu hedef seçimi (ekleme + ölçüm ortak) ──
                                Text(
                                    text = if (olcumMu) "Hangi hedeflere ölçüm gireceksiniz?" else "Madde eklenecek hedefleri seçin:",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(Modifier.height(6.dp))
                                CokluHedefSecici(
                                    hedefler = hedefler,
                                    secilenKimlikler = secilenHedefKimlikler,
                                    onDegisim = { kimlik ->
                                        secilenHedefKimlikler =
                                            if (kimlik in secilenHedefKimlikler) secilenHedefKimlikler - kimlik
                                            else secilenHedefKimlikler + kimlik
                                        yazimHatasi = null
                                    }
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (secilenHedefKimlikler.isEmpty()) {
                                        "Devam etmek için en az bir hedef seçin."
                                    } else {
                                        "${secilenHedefKimlikler.size} hedef seçildi"
                                    },
                                    fontSize = 11.sp,
                                    color = if (secilenHedefKimlikler.isNotEmpty()) Color(0xFF1D9E75) else MaterialTheme.colorScheme.tertiary
                                )

                                yazimHatasi?.let { hata ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(hata, color = MaterialTheme.colorScheme.error, fontSize = 11.sp, lineHeight = 14.sp)
                                }
                                Spacer(Modifier.height(8.dp))

                                Button(
                                    onClick = {
                                        if (olcumMu) {
                                            yazimHatasi = null
                                            olcumGirisAsamasi = true
                                        } else {
                                            eklemeTamamla()
                                        }
                                    },
                                    enabled = secilenHedefKimlikler.isNotEmpty() && !yaziliyor && !olcumYaziliyor,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        when {
                                            yaziliyor -> "Kaydediliyor..."
                                            olcumMu -> "Ölçümü Başlat (${secilenHedefKimlikler.size} hedef)"
                                            else -> "Seçili ${secilenHedefKimlikler.size} Hedefe Ekle"
                                        }
                                    )
                                }
                            } else {
                                // ── Faz 2: hedef başına ölçüm girişi (Madde 5b) ──
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "İşlenen: ${islenenOlcumHedefleri.size} / ${secilenHedefKimlikler.size}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    if (olcumYaziliyor) {
                                        Text("Kaydediliyor...", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Spacer(Modifier.height(6.dp))

                                secilenHedefKimlikler.forEach { kimlik ->
                                    val hedef = hedefler.firstOrNull { it.kimlik == kimlik } ?: return@forEach
                                    val islenendi = kimlik in islenenOlcumHedefleri
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (islenendi) Color(0xFF1D9E75).copy(alpha = 0.08f)
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        ),
                                        border = BorderStroke(
                                            1.dp,
                                            if (islenendi) Color(0xFF1D9E75).copy(alpha = 0.4f)
                                            else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = if (hedef.siseMi) Icons.Rounded.WaterDrop else Icons.Rounded.Science,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    hedef.etiket,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (islenendi) {
                                                    Icon(
                                                        Icons.Rounded.CheckCircle,
                                                        contentDescription = "Ölçüldü",
                                                        tint = Color(0xFF1D9E75),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }

                                            if (islenendi) {
                                                Spacer(Modifier.height(4.dp))
                                                buAdimOlcumleri[kimlik]?.forEach { kayit ->
                                                    Text(
                                                        text = listOf(kayit.ad, kayit.deger, kayit.birim)
                                                            .filter { it.isNotBlank() }
                                                            .joinToString(" "),
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            } else {
                                                val degerMetni = hedefDegerler[kimlik]
                                                    ?: step.measuredValue?.trim().orEmpty()
                                                Spacer(Modifier.height(6.dp))
                                                OutlinedTextField(
                                                    value = degerMetni,
                                                    onValueChange = { deger ->
                                                        hedefDegerler = hedefDegerler + (kimlik to deger)
                                                        yazimHatasi = null
                                                    },
                                                    label = { Text("Değer", fontSize = 11.sp) },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    modifier = Modifier.fillMaxWidth(),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                Spacer(Modifier.height(6.dp))
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    SetupIcerikMantik.OLCUM_KISAYOLLARI.forEach { kisayol ->
                                                        FilterChip(
                                                            selected = false,
                                                            onClick = {
                                                                val birim = step.unit?.trim()?.takeIf { it.isNotEmpty() }
                                                                    ?: SetupIcerikMantik.olcumKisayolBirimi(kisayol)
                                                                olcumKaydet(kimlik, kisayol, degerMetni, birim)
                                                            },
                                                            label = { Text(kisayol, fontSize = 11.sp) }
                                                        )
                                                    }
                                                    FilterChip(
                                                        selected = false,
                                                        onClick = {
                                                            serbestAd = ""
                                                            serbestDeger = degerMetni
                                                            serbestBirim = step.unit?.trim().orEmpty()
                                                            serbestHedef = kimlik
                                                        },
                                                        label = { Text("Serbest", fontSize = 11.sp) },
                                                        leadingIcon = {
                                                            Icon(
                                                                Icons.Rounded.Edit,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }

                                yazimHatasi?.let { hata ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(hata, color = MaterialTheme.colorScheme.error, fontSize = 11.sp, lineHeight = 14.sp)
                                }
                                Spacer(Modifier.height(4.dp))
                                TextButton(
                                    onClick = { if (!adimTamamlandi) { adimTamamlandi = true; onNextStep() } },
                                    enabled = !olcumYaziliyor,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Kaydetmeden Geç", fontSize = 12.sp)
                                }
                            }
                        }
                    } else if (step.type == "WAIT") {
                        if (timeRemaining > 0 && !isTimerRunning) {
                            Button(
                                onClick = {
                                    timerEndTimeMillis = System.currentTimeMillis() + timeRemaining * 1000L
                                    isTimerRunning = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Süreyi Başlat")
                            }
                        } else if (timeRemaining > 0 && isTimerRunning) {
                            Button(onClick = { }, enabled = false, modifier = Modifier.fillMaxWidth()) {
                                Text("Bekleniyor...")
                            }
                        } else {
                            Button(
                                onClick = {
                                    com.labmate.app.logic.receiver.TimerAlarmHelper.cancelTimerAlarm(context, executorTimerId)
                                    onNextStep()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Geç")
                            }
                        }
                    } else {
                        Button(onClick = onNextStep, modifier = Modifier.fillMaxWidth()) {
                            Text("Geç")
                        }
                    }
                }
            }
        }
    }

    // Serbest ölçüm dialogu (ad + değer + birim; hedef kartından açılır).
    serbestHedef?.let { hedefKimlik ->
        var serbestHata by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { serbestHedef = null; serbestHata = null },
            title = { Text("Serbest Ölçüm", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Hedef: $hedefKimlik", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                    OutlinedTextField(
                        value = serbestAd,
                        onValueChange = { serbestAd = it; serbestHata = null },
                        label = { Text("Ölçüm Adı (örn. pH)") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serbestDeger,
                        onValueChange = { serbestDeger = it; serbestHata = null },
                        label = { Text("Değer") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serbestBirim,
                        onValueChange = { serbestBirim = it },
                        label = { Text("Birim") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    serbestHata?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ad = serbestAd.trim()
                    val deger = serbestDeger.trim()
                    when {
                        ad.isEmpty() -> serbestHata = "Ölçüm adı boş olamaz."
                        !AdimYazimMantik.olcumDegerGecerliMi(deger) ->
                            serbestHata = "Değer alanına geçerli bir sayı girin (örn. 25 veya 3,5)."
                        else -> {
                            val hedef = hedefKimlik
                            val birim = serbestBirim
                            serbestHedef = null
                            serbestHata = null
                            olcumKaydet(hedef, ad, deger, birim)
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { serbestHedef = null; serbestHata = null }) { Text("Vazgeç") }
            }
        )
    }
}

/**
 * Madde 4b — Yürütücü çoklu hedef seçici: deneyin tüpleri/şişesi/plaka kuyuları
 * onay kutulu satırlarla listelenir; seçili satır görsel olarak ayrışır
 * (check ikonu + primaryContainer zemin). Ekleme ve ölçüm adımlarında ortak kullanılır.
 */
@Composable
private fun CokluHedefSecici(
    hedefler: List<AdimYazimMantik.YurutucuHedef>,
    secilenKimlikler: Set<String>,
    onDegisim: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 200.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        hedefler.forEach { hedef ->
            val secili = hedef.kimlik in secilenKimlikler
            Surface(
                onClick = { onDegisim(hedef.kimlik) },
                shape = RoundedCornerShape(10.dp),
                color = if (secili) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (secili) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (secili) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = if (secili) "Seçili" else "Seçili değil",
                        tint = if (secili) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = if (hedef.siseMi) Icons.Rounded.WaterDrop else Icons.Rounded.Science,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = hedef.etiket,
                        fontSize = 13.sp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

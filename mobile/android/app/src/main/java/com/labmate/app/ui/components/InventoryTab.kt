package com.labmate.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.EnvanterKayit
import com.labmate.app.data.LabMateRepository
import com.labmate.app.data.Project
import com.labmate.app.logic.InventoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val BIRIMLER = listOf("µL", "mL", "L", "mg", "g", "kg", "adet", "tane")
private val SAKLAMA_KOSULLARI = listOf(
    "Oda Sıcaklığı", "+4°C", "-20°C", "-80°C", "Sıvı Azot", "Karanlık", "Belirtilmemiş"
)
private val SIRALAMA_SECMENLERI = listOf("Ad", "Miktar", "SKT", "Güncelleme")

private fun gosterSayi(deger: Double): String {
    val yuvarlanmis = Math.round(deger * 1000.0) / 1000.0
    return if (yuvarlanmis % 1.0 == 0.0) yuvarlanmis.toLong().toString() else yuvarlanmis.toString()
}

private fun sonEsitlemeSaati(iso: String?): String {
    val ham = iso?.trim().orEmpty()
    if (ham.isEmpty()) return ""
    return try {
        LocalDateTime.parse(ham).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
    } catch (e: Exception) {
        ham.substringAfterLast('T', "")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryTab(
    project: Project,
    repository: LabMateRepository,
    onUpdate: (Project) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var sekme by rememberSaveable { mutableStateOf(0) }
    var arama by rememberSaveable { mutableStateOf("") }
    var sira by rememberSaveable { mutableStateOf(0) }
    var versiyon by remember { mutableStateOf(0) }
    val repoEnvanterVersiyon by repository.envanterVersiyon.collectAsState()

    var labKayitlari by remember { mutableStateOf<List<EnvanterKayit>>(emptyList()) }
    var projeKayitlari by remember { mutableStateOf<List<EnvanterKayit>>(emptyList()) }
    var projeler by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var yukleniyor by remember { mutableStateOf(true) }

    var formAcik by remember { mutableStateOf(false) }
    var duzenlenecek by remember { mutableStateOf<EnvanterKayit?>(null) }
    var detay by remember { mutableStateOf<EnvanterKayit?>(null) }
    var silinecek by remember { mutableStateOf<EnvanterKayit?>(null) }
    var kullanilacak by remember { mutableStateOf<EnvanterKayit?>(null) }

    val hatayiGoster: (String) -> Unit = { mesaj ->
        scope.launch { snackbarHostState.showSnackbar(mesaj) }
    }

    LaunchedEffect(project.id) {
        withContext(Dispatchers.IO) {
            try {
                InventoryStore.init(context)
                repository.esitleEnvanter()
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(project.id, versiyon, repoEnvanterVersiyon) {
        val yukari = withContext(Dispatchers.IO) {
            try {
                InventoryStore.init(context)
            } catch (e: Exception) {
                // envRoot hazir degilse liste bos kalir; sonraki denemede yeniden acilir
            }
            Triple(
                EnvanterKayit.labKayitlari(),
                EnvanterKayit.projeKayitlari(project.id),
                repository.projects.value
                    .filter { it.isReadable }
                    .map { it.id to it.ad }
                    .sortedBy { it.second.lowercase() }
            )
        }
        labKayitlari = yukari.first
        projeKayitlari = yukari.second
        projeler = yukari.third
        yukleniyor = false
    }

    LaunchedEffect(project.id, project.envanterMigrated) {
        if (project.envanterMigrated) return@LaunchedEffect
        val tasindi = withContext(Dispatchers.IO) {
            try {
                InventoryStore.init(context)
                InventoryStore.migrateProjectToStore(project)
                true
            } catch (e: Exception) {
                false
            }
        }
        if (tasindi) {
            onUpdate(project)
            versiyon++
        }
    }

    val durum by produceState(initialValue = repository.envanterDurum()) {
        while (true) {
            value = repository.envanterDurum()
            delay(1500)
        }
    }

    val envanterHata = repository.envanterHata.collectAsState().value

    val aktifListe = if (sekme == 0) labKayitlari else projeKayitlari
    val filtreli = remember(aktifListe, arama, sira) {
        val q = arama.trim()
        val taban = if (q.isEmpty()) aktifListe else aktifListe.filter {
            com.labmate.app.logic.AramaEslestirici.eslesiyorMuCoklu(
                listOf(it.ad, it.notlar, it.lokasyon),
                q
            )
        }
        when (sira) {
            1 -> taban.sortedBy { it.miktar }
            2 -> taban.sortedWith(compareBy({ it.skt.isEmpty() }, { it.skt }))
            3 -> taban.sortedByDescending { it.guncelleme }
            else -> taban.sortedBy { it.ad.lowercase() }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (envanterHata != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            envanterHata,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                DurumRozeti(
                    senkron = durum.senkron,
                    offline = durum.offline,
                    sonEsitleme = sonEsitlemeSaati(durum.sonEsitleme)
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { repository.esitleEnvanter() }
                        versiyon++
                    }
                }) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Şimdi Eşitle", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }

            TabRow(
                selectedTabIndex = sekme,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(
                    selected = sekme == 0,
                    onClick = { sekme = 0 },
                    text = {
                        Text(
                            "LAB ENVANTERİ (${labKayitlari.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                )
                Tab(
                    selected = sekme == 1,
                    onClick = { sekme = 1 },
                    text = {
                        Text(
                            "PROJE ENVANTERİ (${projeKayitlari.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = arama,
                    onValueChange = { arama = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Kimyasal / Envanter ara...", color = MaterialTheme.colorScheme.tertiary) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    singleLine = true,
                    shape = RoundedCornerShape(15.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                SiraMenu(secili = sira, onSec = { sira = it })
            }

            Spacer(modifier = Modifier.height(12.dp))

            when {
                yukleniyor -> Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                }

                aktifListe.isEmpty() -> BosDurum(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    baslik = if (sekme == 0) "Laboratuvar envanterinde kayıt yok." else "Bu projede envanter kaydı yok.",
                    onIlkKayit = { duzenlenecek = null; formAcik = true }
                )

                filtreli.isEmpty() -> BosDurum(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    baslik = "Aramanızla eşleşen envanter kaydı bulunamadı.",
                    onIlkKayit = null
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtreli, key = { it.eid }) { kayit ->
                        EnvanterSatir(
                            kayit = kayit,
                            gosterKullan = sekme == 1,
                            onTikla = { detay = kayit },
                            onKullan = { kullanilacak = kayit }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { duzenlenecek = null; formAcik = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Yeni Envanter Kaydı Ekle", tint = MaterialTheme.colorScheme.onPrimary)
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp)
        )
    }

    if (formAcik) {
        EnvanterFormDialog(
            baslangic = duzenlenecek,
            projeId = project.id,
            projeler = projeler,
            varsayilanLab = (sekme == 0),
            onKapat = { formAcik = false; duzenlenecek = null },
            onHata = hatayiGoster,
            onKaydedildi = {
                formAcik = false
                duzenlenecek = null
                versiyon++
            }
        )
    }

    detay?.let { kayit ->
        EnvanterDetayDialog(
            kayit = kayit,
            projeId = project.id,
            projeler = projeler,
            gosterBagla = sekme == 0,
            onDuzenle = { detay = null; duzenlenecek = kayit; formAcik = true },
            onSil = { detay = null; silinecek = kayit },
            onBaglaDegisti = {
                scope.launch {
                    val taze = withContext(Dispatchers.IO) {
                        InventoryStore.tumunuOku()[kayit.eid]?.let { EnvanterKayit.from(it) }
                    }
                    detay = taze ?: kayit
                    versiyon++
                }
            },
            onHata = hatayiGoster,
            onKapat = { detay = null }
        )
    }

    silinecek?.let { kayit ->
        AlertDialog(
            onDismissRequest = { silinecek = null },
            title = { Text("Sil", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold) },
            text = { Text("'${kayit.ad}' envanter kaydı silinsin mi?", color = MaterialTheme.colorScheme.onSurface) },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val tamam = withContext(Dispatchers.IO) {
                                try {
                                    InventoryStore.tombstone(kayit.eid)
                                } catch (e: Exception) {
                                    false
                                }
                            }
                            silinecek = null
                            if (tamam) versiyon++ else hatayiGoster("Envanter kaydı silinemedi.")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Sil", color = MaterialTheme.colorScheme.onError) }
            },
            dismissButton = {
                TextButton(onClick = { silinecek = null }) { Text("İptal", color = MaterialTheme.colorScheme.tertiary) }
            }
        )
    }

    kullanilacak?.let { kayit ->
        StokDusmeDialog(
            kayit = kayit,
            projeId = project.id,
            onKapat = { kullanilacak = null },
            onSonuc = { mesaj ->
                kullanilacak = null
                versiyon++
                hatayiGoster(mesaj)
            }
        )
    }
}

@Composable
private fun DurumRozeti(senkron: Boolean, offline: Boolean, sonEsitleme: String) {
    val ikon = when {
        senkron -> Icons.Rounded.Sync
        offline -> Icons.Rounded.CloudOff
        else -> Icons.Rounded.CloudDone
    }
    val metin = when {
        senkron -> "Senkronize ediliyor..."
        offline -> "Çevrimdışı — yerel liste"
        else -> "Senkronize"
    }
    val renk = when {
        senkron -> MaterialTheme.colorScheme.primary
        offline -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.alpha(if (offline) 0.55f else 1f)
    ) {
        Icon(ikon, contentDescription = null, modifier = Modifier.size(14.dp), tint = renk)
        Spacer(modifier = Modifier.width(4.dp))
        Text(metin, fontSize = 11.sp, color = renk, fontWeight = FontWeight.Bold)
        if (sonEsitleme.isNotEmpty()) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                "Son eşitleme: $sonEsitleme",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
private fun SiraMenu(secili: Int, onSec: (Int) -> Unit) {
    var acik by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { acik = true }) {
            Icon(Icons.Rounded.Sort, contentDescription = "Sırala", tint = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = acik, onDismissRequest = { acik = false }) {
            SIRALAMA_SECMENLERI.forEachIndexed { index, ad ->
                DropdownMenuItem(
                    text = {
                        Text(
                            if (index == secili) "✓ $ad" else ad,
                            fontWeight = if (index == secili) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = { onSec(index); acik = false }
                )
            }
        }
    }
}

@Composable
private fun BosDurum(modifier: Modifier = Modifier, baslik: String, onIlkKayit: (() -> Unit)?) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Rounded.Science,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.tertiary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(baslik, color = MaterialTheme.colorScheme.tertiary, fontSize = 14.sp)
            if (onIlkKayit != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onIlkKayit,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(15.dp)
                ) { Text("İlk envanter kaydını ekle", color = MaterialTheme.colorScheme.onPrimary) }
            }
        }
    }
}

@Composable
private fun CapsuleRozet(metin: String, renk: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = renk.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, renk.copy(alpha = 0.4f))
    ) {
        Text(
            metin,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = renk,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun EnvanterSatir(
    kayit: EnvanterKayit,
    gosterKullan: Boolean,
    onTikla: () -> Unit,
    onKullan: () -> Unit
) {
    val uyari = kayit.uyariGerekir
    val sktUyari = kayit.sktGecmis
    val kenar = when {
        uyari -> MaterialTheme.colorScheme.error
        sktUyari -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = if (uyari) MaterialTheme.colorScheme.error.copy(alpha = 0.06f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, kenar),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onTikla)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Science,
                        contentDescription = null,
                        tint = if (uyari) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        kayit.ad,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (uyari) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = "Stok uyarısı",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (kayit.labKapsami) {
                        Spacer(modifier = Modifier.width(6.dp))
                        CapsuleRozet(metin = "LAB", renk = Color(0xFF8083FF))
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${gosterSayi(kayit.miktar)} ${kayit.birim}",
                        color = if (uyari) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp
                    )
                    if (kayit.skt.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "SKT: ${kayit.skt}",
                            fontSize = 11.sp,
                            color = if (sktUyari) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                            fontWeight = if (sktUyari) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                if (kayit.lokasyon.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(kayit.lokasyon, fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary, maxLines = 1)
                }
            }
            if (gosterKullan) {
                Spacer(modifier = Modifier.width(6.dp))
                TextButton(onClick = onKullan, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                    Text("Kullan", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EnvanterFormDialog(
    baslangic: EnvanterKayit?,
    projeId: String,
    projeler: List<Pair<String, String>>,
    varsayilanLab: Boolean = false,
    onKapat: () -> Unit,
    onHata: (String) -> Unit,
    onKaydedildi: () -> Unit
) {
    val duzenleme = baslangic != null
    val scope = rememberCoroutineScope()
    val kayit = baslangic

    var kapsamLab by rememberSaveable(inputs = arrayOf(duzenleme, varsayilanLab)) {
        mutableStateOf(
            if (kayit != null) kayit.kapsam == InventoryStore.KAPSAM_LAB
            else varsayilanLab
        )
    }
    var seciliProjeler by remember {
        mutableStateOf(
            when {
                kayit == null && varsayilanLab -> emptySet()
                kayit == null -> setOf(projeId)
                kayit.labKapsami -> emptySet()
                else -> kayit.projeIds.toSet()
            }
        )
    }
    var ad by rememberSaveable { mutableStateOf(kayit?.ad ?: "") }
    var miktarMetin by rememberSaveable { mutableStateOf(kayit?.let { gosterSayi(it.miktar) } ?: "") }
    var birim by rememberSaveable { mutableStateOf(kayit?.birim ?: "mg") }
    var skt by rememberSaveable { mutableStateOf(kayit?.skt ?: "") }
    var saklama by rememberSaveable { mutableStateOf(kayit?.saklamaKosulu ?: "Oda Sıcaklığı") }
    var lokasyon by rememberSaveable { mutableStateOf(kayit?.lokasyon ?: "") }
    var esikMetin by rememberSaveable { mutableStateOf(kayit?.let { gosterSayi(it.uyariEsigi) } ?: "") }
    var notlar by rememberSaveable { mutableStateOf(kayit?.notlar ?: "") }
    var sahip by rememberSaveable { mutableStateOf(kayit?.sahip ?: "") }
    var tarih by rememberSaveable { mutableStateOf(kayit?.tarih ?: LocalDate.now().toString()) }
    var tarihAcik by remember { mutableStateOf(false) }

    // Kimyasal & Molekül Bilgisi (Opsiyonel)
    var kimyasalModu by rememberSaveable { mutableStateOf(kayit?.molAgirligi != null) }
    var mwMetin by rememberSaveable {
        mutableStateOf(kayit?.molAgirligi?.let { gosterSayi(it) } ?: "")
    }
    // 1 Molar için X gram / Y mL alternatifi
    var birMolarGirdiModu by rememberSaveable { mutableStateOf(false) }
    var birMolarKutleMetin by rememberSaveable { mutableStateOf("") }
    var birMolarKutleBirimi by rememberSaveable { mutableStateOf("g") } // g veya mg
    var birMolarHacimMetin by rememberSaveable { mutableStateOf("1000") } // mL

    fun hesaplaMwGirdiden() {
        val k = birMolarKutleMetin.trim().replace(",", ".").toDoubleOrNull() ?: return
        val v = birMolarHacimMetin.trim().replace(",", ".").toDoubleOrNull() ?: return
        if (k > 0 && v > 0) {
            val kGram = if (birMolarKutleBirimi == "mg") k / 1000.0 else k
            val vLitre = v / 1000.0
            val hesaplananMw = kGram / vLitre
            mwMetin = String.format(java.util.Locale.US, "%.3f", hesaplananMw).trimEnd('0').trimEnd('.')
        }
    }

    val hataMetni: String? = when {
        ad.trim().isEmpty() -> "Ad alanı zorunludur."
        miktarMetin.trim().isEmpty() -> "Miktar alanı zorunludur."
        miktarMetin.trim().replace(",", ".").toDoubleOrNull()?.let { it < 0.0 } == true ->
            "Miktar negatif olamaz."

        !kapsamLab && seciliProjeler.isEmpty() -> "En az bir proje seçilmelidir."
        else -> null
    }

    if (tarihAcik) {
        val seciliTarih = runCatching { LocalDate.parse(tarih) }.getOrElse { LocalDate.now() }
        val secici = rememberDatePickerState(
            initialSelectedDateMillis = seciliTarih.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { tarihAcik = false },
            confirmButton = {
                TextButton(onClick = {
                    secici.selectedDateMillis?.let {
                        tarih = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    tarihAcik = false
                }) { Text("Tamam", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { tarihAcik = false }) { Text("İptal", color = MaterialTheme.colorScheme.tertiary) }
            }
        ) { DatePicker(state = secici) }
    }

    AlertDialog(
        onDismissRequest = onKapat,
        title = {
            Text(
                if (duzenleme) "Envanter Kaydını Düzenle" else "Yeni Envanter Kaydı",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text("KAPSAM", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = !kapsamLab,
                        onClick = {
                            kapsamLab = false
                            if (seciliProjeler.isEmpty() && projeId.isNotBlank()) {
                                seciliProjeler = setOf(projeId)
                            }
                        },
                        label = { Text("Proje özel") },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    FilterChip(
                        selected = kapsamLab,
                        onClick = {
                            kapsamLab = true
                        },
                        label = { Text("Lab") },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                if (!kapsamLab) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        "PROJELER (en az 1)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (seciliProjeler.isEmpty()) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (projeler.isEmpty()) {
                        Text("Kayıtlı proje yok.", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                    } else {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            projeler.forEach { (pid, pAd) ->
                                FilterChip(
                                    selected = pid in seciliProjeler,
                                    onClick = {
                                        seciliProjeler =
                                            if (pid in seciliProjeler) seciliProjeler - pid
                                            else seciliProjeler + pid
                                    },
                                    label = { Text(pAd, fontSize = 12.sp, maxLines = 1) }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = ad,
                    onValueChange = { ad = it },
                    label = { Text("Ad *") },
                    isError = ad.trim().isEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row {
                    OutlinedTextField(
                        value = miktarMetin,
                        onValueChange = { miktarMetin = it },
                        label = { Text("Miktar *") },
                        isError = miktarMetin.trim().isEmpty(),
                        modifier = Modifier.weight(1.4f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedTextField(
                        value = birim,
                        onValueChange = { birim = it },
                        label = { Text("Birim *") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BIRIMLER.forEach { b ->
                        FilterChip(
                            selected = birim == b,
                            onClick = { birim = b },
                            label = { Text(b, fontSize = 11.sp) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = skt,
                    onValueChange = { skt = it },
                    label = { Text("SKT (YYYY-MM-DD)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { tarihAcik = true }) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = "Takvimden seç")
                        }
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))
                SaklamaAlani(deger = saklama, onDegis = { saklama = it })

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = lokasyon,
                    onValueChange = { lokasyon = it },
                    label = { Text("Konum") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = esikMetin,
                    onValueChange = { esikMetin = it },
                    label = { Text("Uyarı Eşiği") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        Text(
                            "Bu değerin altına düşülürse stok uyarısı gösterilir.",
                            fontSize = 10.sp
                        )
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = notlar,
                    onValueChange = { notlar = it },
                    label = { Text("Notlar") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4
                )

                Spacer(modifier = Modifier.height(12.dp))
                // ── Kimyasal & Molekül Bilgisi (Opsiyonel) ───────────────────
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().clickable { kimyasalModu = !kimyasalModu }
                        ) {
                            Text(
                                "⚗️ Kimyasal / Molekül Özellikleri",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Switch(
                                checked = kimyasalModu,
                                onCheckedChange = { kimyasalModu = it }
                            )
                        }

                        if (kimyasalModu) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !birMolarGirdiModu,
                                    onClick = { birMolarGirdiModu = false },
                                    label = { Text("Doğrudan MW (g/mol)", fontSize = 11.sp) }
                                )
                                FilterChip(
                                    selected = birMolarGirdiModu,
                                    onClick = { birMolarGirdiModu = true },
                                    label = { Text("1 M İçin Kütle", fontSize = 11.sp) }
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            if (!birMolarGirdiModu) {
                                OutlinedTextField(
                                    value = mwMetin,
                                    onValueChange = { mwMetin = it },
                                    label = { Text("Molekül Ağırlığı (MW - g/mol)") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    supportingText = {
                                        Text(
                                            "Örn: NaCl için 58.44 g/mol. Çözelti hesaplarında otomatik kullanılır.",
                                            fontSize = 10.sp
                                        )
                                    }
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "1 Molar (1 M) çözelti hazırlamak için:",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = birMolarKutleMetin,
                                            onValueChange = {
                                                birMolarKutleMetin = it
                                                hesaplaMwGirdiden()
                                            },
                                            label = { Text("Kütle") },
                                            modifier = Modifier.weight(1.5f),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                        )
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            FilterChip(
                                                selected = birMolarKutleBirimi == "g",
                                                onClick = {
                                                    birMolarKutleBirimi = "g"
                                                    hesaplaMwGirdiden()
                                                },
                                                label = { Text("g", fontSize = 11.sp) }
                                            )
                                            FilterChip(
                                                selected = birMolarKutleBirimi == "mg",
                                                onClick = {
                                                    birMolarKutleBirimi = "mg"
                                                    hesaplaMwGirdiden()
                                                },
                                                label = { Text("mg", fontSize = 11.sp) }
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = birMolarHacimMetin,
                                            onValueChange = {
                                                birMolarHacimMetin = it
                                                hesaplaMwGirdiden()
                                            },
                                            label = { Text("Çözelti Hacmi (mL)") },
                                            modifier = Modifier.weight(1f),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                        )
                                    }
                                    if (mwMetin.isNotBlank()) {
                                        Text(
                                            "➜ Türetilen MW: $mwMetin g/mol",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = sahip,
                    onValueChange = { sahip = it },
                    label = { Text("Sahip") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !duzenleme,
                    supportingText = if (duzenleme) {
                        { Text("Sahip alanı düzenlenirken değiştirilemez.", fontSize = 10.sp) }
                    } else null
                )

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Tarih: $tarih",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.tertiary
                )

                if (hataMetni != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(hataMetni, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = hataMetni == null,
                onClick = {
                    val miktarSayi = miktarMetin.trim().replace(",", ".").toDoubleOrNull() ?: 0.0
                    val esikSayi = esikMetin.trim().replace(",", ".").toDoubleOrNull() ?: 0.0
                    val girilenMw = if (kimyasalModu) mwMetin.trim().replace(",", ".").toDoubleOrNull() else null
                    scope.launch {
                        val sonuc = withContext(Dispatchers.IO) {
                            try {
                                if (duzenleme) {
                                    val alanlar = buildMap<String, Any?> {
                                        put("ad", ad.trim())
                                        put("miktar", miktarSayi)
                                        put("birim", birim)
                                        put("skt", skt)
                                        put("saklama_kosulu", saklama)
                                        put("lokasyon", lokasyon)
                                        put("uyari_esigi", esikSayi)
                                        put("notlar", notlar)
                                        put("tarih", tarih)
                                        put("kapsam", if (kapsamLab) InventoryStore.KAPSAM_LAB else InventoryStore.KAPSAM_PROJE)
                                        put("proje_ids", if (kapsamLab) emptyList() else seciliProjeler.toList())
                                        if (girilenMw != null && girilenMw > 0) {
                                            put("mol_agirligi", girilenMw)
                                        }
                                    }.filterKeys { it in InventoryStore.GUNCELLE_ALANLARI }
                                    InventoryStore.guncelle(kayit!!.eid, alanlar)
                                    "Kayıt güncellendi."
                                } else {
                                    val yeniKayit = mutableMapOf<String, Any?>(
                                        "ad" to ad.trim(),
                                        "miktar" to miktarSayi,
                                        "birim" to birim,
                                        "skt" to skt,
                                        "saklama_kosulu" to saklama,
                                        "lokasyon" to lokasyon,
                                        "uyari_esigi" to esikSayi,
                                        "notlar" to notlar,
                                        "tarih" to tarih,
                                        "sahip" to sahip,
                                        "kapsam" to if (kapsamLab) InventoryStore.KAPSAM_LAB else InventoryStore.KAPSAM_PROJE,
                                        "proje_ids" to if (kapsamLab) emptyList() else seciliProjeler.toList()
                                    )
                                    if (girilenMw != null && girilenMw > 0) {
                                        yeniKayit["mol_agirligi"] = girilenMw
                                    }
                                    InventoryStore.ekle(
                                        yeniKayit,
                                        hedef = if (kapsamLab) InventoryStore.KAPSAM_LAB
                                        else seciliProjeler.first()
                                    )
                                    "Kayıt eklendi."
                                }
                            } catch (e: Exception) {
                                (e.message ?: "Beklenmeyen bir hata oluştu.")
                            }
                        }
                        if (sonuc == "Kayıt eklendi." || sonuc == "Kayıt güncellendi.") onKaydedildi()
                        else onHata(sonuc)
                    }
                }
            ) { Text(if (duzenleme) "Kaydet" else "Ekle", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onKapat) { Text("İptal", color = MaterialTheme.colorScheme.tertiary) }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SaklamaAlani(deger: String, onDegis: (String) -> Unit) {
    var acik by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = acik, onExpandedChange = { acik = it }) {
        OutlinedTextField(
            value = deger,
            onValueChange = {},
            readOnly = true,
            label = { Text("Saklama Koşulu") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = acik) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
            singleLine = true
        )
        ExposedDropdownMenu(expanded = acik, onDismissRequest = { acik = false }) {
            SAKLAMA_KOSULLARI.forEach { kosul ->
                DropdownMenuItem(
                    text = { Text(kosul) },
                    onClick = {
                        onDegis(kosul)
                        acik = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EnvanterDetayDialog(
    kayit: EnvanterKayit,
    projeId: String,
    projeler: List<Pair<String, String>>,
    gosterBagla: Boolean,
    onDuzenle: () -> Unit,
    onSil: () -> Unit,
    onBaglaDegisti: () -> Unit,
    onHata: (String) -> Unit,
    onKapat: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val baglandi = kayit.bagliMu(projeId)
    val baglaGoster = gosterBagla && kayit.baglaGerekir(projeId)

    AlertDialog(
        onDismissRequest = onKapat,
        title = {
            Text(
                kayit.ad,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (kayit.labKapsami) {
                        CapsuleRozet(metin = "LAB", renk = Color(0xFF8083FF))
                        Spacer(modifier = Modifier.width(6.dp))
                    } else {
                        CapsuleRozet(metin = "PROJE", renk = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    if (kayit.uyariGerekir) {
                        CapsuleRozet(metin = "STOK DÜŞÜK", renk = MaterialTheme.colorScheme.error)
                    }
                    if (kayit.sktGecmis) {
                        Spacer(modifier = Modifier.width(6.dp))
                        CapsuleRozet(metin = "SKT GEÇTİ", renk = MaterialTheme.colorScheme.error)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                DetaySatir("Miktar", "${gosterSayi(kayit.miktar)} ${kayit.birim}")
                if (kayit.molAgirligi != null && kayit.molAgirligi > 0) {
                    DetaySatir("Molekül Ağırlığı (MW)", "${gosterSayi(kayit.molAgirligi)} g/mol")
                }
                if (kayit.skt.isNotEmpty()) DetaySatir("SKT", kayit.skt)
                if (kayit.saklamaKosulu.isNotEmpty()) DetaySatir("Saklama", kayit.saklamaKosulu)
                if (kayit.lokasyon.isNotEmpty()) DetaySatir("Konum", kayit.lokasyon)
                if (kayit.uyariEsigi > 0) DetaySatir("Uyarı Eşiği", gosterSayi(kayit.uyariEsigi))
                if (kayit.notlar.isNotEmpty()) DetaySatir("Notlar", kayit.notlar)
                if (kayit.tarih.isNotEmpty()) DetaySatir("Tarih", kayit.tarih)
                if (kayit.sahip.isNotEmpty()) DetaySatir("Sahip", kayit.sahip)
                if (kayit.guncelleme.isNotEmpty()) DetaySatir("Güncelleme", kayit.guncelleme)

                val pAdlar = kayit.projeIds
                    .mapNotNull { pid -> projeler.firstOrNull { it.first == pid }?.second ?: pid.takeIf { pid == projeId } }
                if (pAdlar.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "PROJELER",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pAdlar.forEach { pAd ->
                            CapsuleRozet(metin = pAd.uppercase(), renk = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }

                if (gosterBagla && (baglaGoster || baglandi)) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Divider(color = MaterialTheme.colorScheme.outline)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (baglaGoster) {
                        val baglanacakAd = projeler.firstOrNull { it.first == projeId }?.second ?: projeId
                        Button(
                            onClick = {
                                scope.launch {
                                    val hata = withContext(Dispatchers.IO) {
                                        try {
                                            InventoryStore.bagla(kayit.eid, projeId)
                                            ""
                                        } catch (e: Exception) {
                                            e.message ?: "Bağlanamadı."
                                        }
                                    }
                                    if (hata.isEmpty()) onBaglaDegisti() else onHata(hata)
                                }
                            },
                            shape = RoundedCornerShape(15.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Bu Projeye Bağla — $baglanacakAd", color = MaterialTheme.colorScheme.onPrimary)
                        }
                    } else if (baglandi) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val hata = withContext(Dispatchers.IO) {
                                        try {
                                            InventoryStore.cikarBag(kayit.eid, projeId)
                                            ""
                                        } catch (e: Exception) {
                                            e.message ?: "Çıkarılamadı."
                                        }
                                    }
                                    if (hata.isEmpty()) onBaglaDegisti() else onHata(hata)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Bu Projeden Bağlantıyı Kaldır", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDuzenle) {
                Text("Düzenle", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSil) {
                    Text("Sil", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onKapat) { Text("Kapat", color = MaterialTheme.colorScheme.tertiary) }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun DetaySatir(etiket: String, deger: String) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(etiket, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
        Text(deger, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun StokDusmeDialog(
    kayit: EnvanterKayit,
    projeId: String,
    onKapat: () -> Unit,
    onSonuc: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var miktarMetin by rememberSaveable { mutableStateOf("") }
    var girilenBirim by rememberSaveable { mutableStateOf(kayit.birim) }

    val girilenSayi = miktarMetin.trim().replace(",", ".").toDoubleOrNull()
    val hata: String? = when {
        miktarMetin.trim().isEmpty() -> "Kullanılacak miktarı girin."
        girilenSayi == null || !girilenSayi.isFinite() -> "Geçerli bir sayı girin."
        girilenSayi < 0 -> "Miktar negatif olamaz."
        else -> null
    }

    AlertDialog(
        onDismissRequest = onKapat,
        title = {
            Text("Stok Düş", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        },
        text = {
            Column {
                Text(
                    "${kayit.ad} — mevcut: ${gosterSayi(kayit.miktar)} ${kayit.birim}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row {
                    OutlinedTextField(
                        value = miktarMetin,
                        onValueChange = { miktarMetin = it },
                        label = { Text("Kullanılan miktar") },
                        isError = hata != null,
                        modifier = Modifier.weight(1.5f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedTextField(
                        value = girilenBirim,
                        onValueChange = { girilenBirim = it },
                        label = { Text("Birim") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BIRIMLER.forEach { b ->
                        FilterChip(
                            selected = girilenBirim == b,
                            onClick = { girilenBirim = b },
                            label = { Text(b, fontSize = 11.sp) }
                        )
                    }
                }
                if (hata != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(hata, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = hata == null,
                onClick = {
                    val adet = girilenSayi ?: return@TextButton
                    scope.launch {
                        val mesaj = withContext(Dispatchers.IO) {
                            try {
                                val hedef = InventoryStore.dusmeHedefi(
                                    projePid = projeId,
                                    malzemeEnvId = kayit.eid,
                                    malzemeAd = kayit.ad
                                ) ?: return@withContext "Envanter kaydı bulunamadı."
                                val sonuc = InventoryStore.azalt(
                                    hedef.dosyaYolu,
                                    hedef.kayit["eid"]?.toString() ?: kayit.eid,
                                    adet,
                                    girilenBirim
                                )
                                if (sonuc.kisitli) {
                                    "Stok yetersiz; stok negatife düşmeyeceğinden 0'a düşürüldü. Kalan: 0 ${kayit.birim}"
                                } else {
                                    "${kayit.ad} stoku düştü, kalan: ${gosterSayi(sonuc.yeniMiktar)} ${kayit.birim}"
                                }
                            } catch (e: Exception) {
                                "Stok düşülemedi: ${e.message ?: "bilinmeyen hata"}"
                            }
                        }
                        onSonuc(mesaj)
                    }
                }
            ) { Text("Düş", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onKapat) { Text("İptal", color = MaterialTheme.colorScheme.tertiary) }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

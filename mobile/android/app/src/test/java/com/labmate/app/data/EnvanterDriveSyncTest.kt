package com.labmate.app.data

import android.content.Context
import android.util.Log
import com.labmate.app.logic.DriveApi
import com.labmate.app.logic.DriveProjectFile
import com.labmate.app.logic.InventoryStore
import com.labmate.app.logic.MasterKeyManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Envanter Drive senkron zinciri — Faz 20 (FD-2).
 *
 * Dogrulananlar:
 *  - hedef secimi: `envanter_paylasim` var/yok dallari + kapsam eslesmesi
 *    (`lab_klasor_id` -> yerel `lab`, `proje_klasor_id` -> yerel `<pid>`)
 *  - dosya adi her hedefte `envanter.json`, icerik `{"kayitlar":[...]}`
 *  - cekme: coklu kaynak (kendi agac + paylasim) union + LWW
 *  - cekme/yukleme hata dayanikliligi (`esitleEnvanter`)
 *
 * Kaynak: `core/backend_web.py:592-620, 622-661, 730-778, 790-818`.
 */
class EnvanterDriveSyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var projectsDir: File
    private lateinit var repo: LabMateRepository
    private lateinit var drive: SahteDrive

    /** Bellek ici Drive sahtesi — klasor/dosya agaci + enjekte edilebilir hatalar. */
    private class SahteDrive : DriveApi {
        data class Klasor(val id: String, val ad: String, val parentId: String?)
        data class Dosya(val id: String, val ad: String, val parentId: String?, val icerik: ByteArray)

        val kok = "KOK_BEN"
        private val klasorler = LinkedHashMap<String, Klasor>()
        private val dosyalar = LinkedHashMap<String, Dosya>()
        private var sayac = 0

        /** `getOrCreateRootFolder()` donusu; null → kendi agac bulunamaz (K6-1). */
        var kokDoner: String? = "KOK_BEN"
        /** true → tum indirmeler null (ag/kapsam hatasi). */
        var indirmeHataTumu = false
        /** Belirli dosya id'sinin indirmesi basarisiz. */
        var indirmeHataIdsi: String? = null
        /** true → tum yazmalar basarisiz. */
        var yazimBasarisiz = false
        /** Dosya (klasor degil) yazim sayisi — ayni klasora tekrar yazim kontrolu. */
        var dosyaYazimSayisi = 0

        fun klasorEkle(id: String, ad: String, parentId: String?) {
            klasorler[id] = Klasor(id, ad, parentId)
        }

        fun klasorYolOlustur(vararg parcalar: String): String {
            var guncel: String? = kok
            for (p in parcalar) {
                val mevcut = klasorler.values.firstOrNull { it.ad == p && it.parentId == guncel }?.id
                guncel = mevcut ?: yeniKlasor(p, guncel)
            }
            return guncel!!
        }

        fun klasorAdiBul(id: String): String? = klasorler[id]?.ad

        fun dosyaYaz(klasorId: String, ad: String, metin: String) {
            val id = "D${++sayac}"
            dosyalar[id] = Dosya(id, ad, klasorId, metin.toByteArray(Charsets.UTF_8))
        }

        fun klasorIcerigi(klasorId: String, ad: String = "envanter.json"): String? =
            dosyalar.values
                .firstOrNull { it.parentId == klasorId && it.ad == ad }
                ?.let { String(it.icerik, Charsets.UTF_8) }

        fun dosyaIdsi(klasorId: String, ad: String = "envanter.json"): String? =
            dosyalar.values.firstOrNull { it.parentId == klasorId && it.ad == ad }?.id

        private fun yeniKlasor(ad: String, parentId: String?): String {
            val id = "K${++sayac}"
            klasorler[id] = Klasor(id, ad, parentId)
            return id
        }

        override suspend fun listProjectFiles(): List<DriveProjectFile>? = null

        override suspend fun downloadFileToByteArray(driveId: String): ByteArray? {
            if (indirmeHataTumu || indirmeHataIdsi == driveId) return null
            return dosyalar[driveId]?.icerik
        }

        override suspend fun getOrCreateRootFolder(): String? = kokDoner

        override suspend fun uploadFile(
            name: String,
            content: ByteArray,
            mimeType: String,
            driveFolderId: String?,
        ): String? {
            val parent = driveFolderId ?: kok
            val id = "N${++sayac}"
            if (mimeType == "application/vnd.google-apps.folder") {
                if (yazimBasarisiz) return null
                klasorler[id] = Klasor(id, name, parent)
            } else {
                if (yazimBasarisiz) return null
                dosyalar[id] = Dosya(id, name, parent, content)
                dosyaYazimSayisi++
            }
            return id
        }

        override suspend fun updateFileContent(
            driveId: String,
            content: ByteArray,
            mimeType: String,
        ): Boolean {
            if (yazimBasarisiz) return false
            val mevcut = dosyalar[driveId] ?: return false
            dosyalar[driveId] = mevcut.copy(icerik = content)
            dosyaYazimSayisi++
            return true
        }

        override suspend fun findFileByName(fileName: String, parentFolderId: String?): String? {
            klasorler.values.firstOrNull { it.ad == fileName && it.parentId == parentFolderId }
                ?.let { return it.id }
            return dosyalar.values
                .firstOrNull { it.ad == fileName && it.parentId == parentFolderId }
                ?.id
        }

        override suspend fun listSubfolders(parentFolderId: String): List<DriveProjectFile>? =
            klasorler.values
                .filter { it.parentId == parentFolderId }
                .map { DriveProjectFile(id = it.id, name = it.ad, modifiedTime = null, size = null) }
    }

    @Before
    fun setUp() {
        MasterKeyManager.sessionPassword = null
        InventoryStore.setEnvRootForTests(tempFolder.newFolder("envanter"))

        mockkStatic(Log::class)
        every { Log.e(any(), any(), any()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.w(any(), any(), any()) } returns 0
        // Log.w overload belirsizligini (String vs Throwable) tip belirterek coz
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.d(any(), any(), any()) } returns 0
        every { Log.d(any(), any()) } returns 0

        val context = mockk<Context>(relaxed = true)
        every { context.filesDir } returns tempFolder.root
        repo = LabMateRepository(context)
        // Arka plan debounce push'u test disina tasi (800 ms gecikmeli).
        InventoryStore.onDegisiklik = null
        projectsDir = File(tempFolder.root, "projects")

        drive = SahteDrive()
        repo.setEnvDriveApiForTest(drive)
    }

    @After
    fun tearDown() {
        repo.setEnvDriveApiForTest(null)
        unmockkStatic(Log::class)
        InventoryStore.onDegisiklik = null
        MasterKeyManager.sessionPassword = null
    }

    // ── Yardimcilar ──────────────────────────────────────────────────────────

    private fun paylasimliProjeYaz(
        pid: String = "p1",
        lab: String? = "LABX",
        proje: String? = "PRJX",
        kok: String? = "KOKX",
    ) {
        val alanlar = buildList {
            lab?.let { add("\"lab_klasor_id\": \"$it\"") }
            proje?.let { add("\"proje_klasor_id\": \"$it\"") }
            kok?.let { add("\"envanter_kok_id\": \"$it\"") }
        }
        File(projectsDir, "LM_Project_$pid.json").writeText(
            """{"id":"$pid","ad":"Deneme","envanter_paylasim":{${alanlar.joinToString(",")}}}""",
            Charsets.UTF_8,
        )
    }

    private fun yerelKayit(
        eid: String,
        ad: String,
        kapsam: String = "lab",
        guncelleme: String = "2026-01-01T00:00:00",
        miktar: Double = 1.0,
    ): Map<String, Any?> = mapOf(
        "eid" to eid,
        "ad" to ad,
        "miktar" to miktar,
        "birim" to "adet",
        "skt" to "",
        "saklama_kosulu" to "",
        "lokasyon" to "",
        "uyari_esigi" to 0.0,
        "notlar" to "",
        "tarih" to "2026-01-01",
        "kapsam" to kapsam,
        "sahip" to "",
        "proje_ids" to if (kapsam == "proje") listOf("p1") else emptyList<String>(),
        "bagli_projeler" to emptyList<String>(),
        "olusturma" to "2026-01-01T00:00:00",
        "guncelleme" to guncelleme,
    )

    private fun uzakJson(kayitlar: List<Map<String, Any?>>): String {
        val govde = kayitlar.joinToString(",") { kayit ->
            val alanlar = kayit.entries.joinToString(",") { (k, v) ->
                when (v) {
                    null -> "\"$k\": null"
                    is String -> "\"$k\": \"$v\""
                    is Boolean, is Number -> "\"$k\": $v"
                    is List<*> -> "\"$k\": [${v.joinToString(",") { "\"$it\"" }}]"
                    else -> "\"$k\": \"$v\""
                }
            }
            "{$alanlar}"
        }
        return """{"kayitlar": [$govde]}"""
    }

    // ── 1. Hedef secimi: push ────────────────────────────────────────────────

    @Test
    fun `paylasim hedefleri masaustu klasorlerine kapsam eslesmesiyle yazilir`() {
        paylasimliProjeYaz(pid = "p1", lab = "LABX", proje = "PRJX")
        drive.klasorEkle("LABX", "paylasim-lab", null)
        drive.klasorEkle("PRJX", "paylasim-p1", null)

        InventoryStore.ekle(mapOf("ad" to "Lab Metanol", "miktar" to 5.0, "birim" to "mL"), "lab")
        InventoryStore.ekle(mapOf("ad" to "Proje Filtrum", "miktar" to 2.0, "birim" to "adet"), "p1")

        val sonuc = runBlocking { repo.syncInventoryToDrive() }

        // Kapsam eslesmesi: LABX -> yerel `lab` icerigi, PRJX -> yerel `p1` icerigi
        val labIcerik = drive.klasorIcerigi("LABX")
        val projeIcerik = drive.klasorIcerigi("PRJX")
        assertNotNull("LABX'ye envanter.json yazilmali", labIcerik)
        assertNotNull("PRJX'ye envanter.json yazilmali", projeIcerik)
        assertTrue(labIcerik!!.contains("Lab Metanol"))
        assertTrue("Kok anahtar `kayitlar` olmali", labIcerik.contains("\"kayitlar\""))
        assertFalse("Kapsam karisik olmamali", labIcerik.contains("Proje Filtrum"))
        assertTrue(projeIcerik!!.contains("Proje Filtrum"))
        assertFalse(projeIcerik.contains("Lab Metanol"))

        // Kendi agac fallback olarak yine yazilir (4 hedef, 4 basarili)
        assertEquals(4, sonuc.toplam)
        assertEquals(4, sonuc.basarili)
    }

    @Test
    fun `paylasim yoksa yalniz kendi agac yazilir`() {
        InventoryStore.ekle(mapOf("ad" to "Lab Etanol", "miktar" to 1.0, "birim" to "mL"), "lab")
        InventoryStore.ekle(mapOf("ad" to "Proje Beher", "miktar" to 3.0, "birim" to "adet"), "p1")

        val sonuc = runBlocking { repo.syncInventoryToDrive() }

        assertEquals(2, sonuc.toplam)
        assertEquals(2, sonuc.basarili)
        val envKok = runBlocking { drive.findFileByName("envanter", "KOK_BEN") }
        assertNotNull(envKok)
        val labKlasor = runBlocking { drive.findFileByName("lab", envKok) }
        assertTrue(drive.klasorIcerigi(labKlasor!!)!!.contains("Lab Etanol"))
        val projelerKok = runBlocking { drive.findFileByName("projeler", envKok) }
        val p1Klasor = runBlocking { drive.findFileByName("p1", projelerKok) }
        assertTrue(drive.klasorIcerigi(p1Klasor!!)!!.contains("Proje Beher"))
    }

    @Test
    fun `kok id kendi agac bulunamazsa envanter_kok_id uzerinden cozulur`() {
        paylasimliProjeYaz(pid = "p1", lab = "LABX", proje = "PRJX", kok = "MASA_KOK")
        drive.klasorEkle("LABX", "paylasim-lab", null)
        drive.klasorEkle("PRJX", "paylasim-p1", null)
        // Masaustunun paylastigi envanter kok'u + alt agac
        drive.klasorEkle("MASA_KOK", "envanter", null)
        drive.klasorEkle("MASA_LAB", "lab", "MASA_KOK")
        drive.kokDoner = null // LabMate_Projects gorunmuyor (drive.file, K6-1)

        InventoryStore.ekle(mapOf("ad" to "Lab Reaktif", "miktar" to 1.0, "birim" to "adet"), "lab")
        val sonuc = runBlocking { repo.syncInventoryToDrive() }

        assertTrue(
            "Kok id altindaki lab klasoru kendi hedef olarak kullanilmali",
            drive.klasorIcerigi("MASA_LAB")!!.contains("Lab Reaktif"),
        )
        assertTrue(drive.klasorIcerigi("LABX")!!.contains("Lab Reaktif"))
        assertEquals(2, sonuc.toplam)
        assertEquals(2, sonuc.basarili)
    }

    @Test
    fun `kok id yokken kok donmezse yalniz paylasim hedefleri yazilir`() {
        paylasimliProjeYaz(pid = "p1", lab = "LABX", proje = "PRJX", kok = null)
        drive.klasorEkle("LABX", "paylasim-lab", null)
        drive.klasorEkle("PRJX", "paylasim-p1", null)
        drive.kokDoner = null

        InventoryStore.ekle(mapOf("ad" to "Lab Tuz", "miktar" to 9.0, "birim" to "g"), "lab")

        val sonuc = runBlocking { repo.syncInventoryToDrive() }

        // Kendi hedef kurulumBasarisiz (kok yok), paylasim yine yazilir
        assertEquals(1, sonuc.basarili)
        assertEquals(2, sonuc.toplam) // 1 paylasim (proje localde yok) + 1 kurulumBasarisiz
        assertTrue(drive.klasorIcerigi("LABX")!!.contains("Lab Tuz"))
        assertNull(runBlocking { drive.findFileByName("envanter", "KOK_BEN") })
    }

    @Test
    fun `ayni drive klasorune ikinci kez yazilmaz`() {
        // Kendi agactaki lab klasoru ile paylasim klasoru **ayni** id
        val envKok = drive.klasorYolOlustur("envanter")
        drive.klasorEkle("LABX", "lab", envKok)
        paylasimliProjeYaz(pid = "p1", lab = "LABX", proje = null, kok = null)
        InventoryStore.ekle(mapOf("ad" to "Lab Iyot", "miktar" to 1.0, "birim" to "g"), "lab")

        val sonuc = runBlocking { repo.syncInventoryToDrive() }

        assertEquals("Ayni parent tek plan girdisi olmali", 1, sonuc.toplam)
        assertEquals(1, sonuc.basarili)
        assertEquals("Dosya yalnizca bir kez yazilmali", 1, drive.dosyaYazimSayisi)
    }

    // ── 2. Cekme: coklu kaynak + LWW ─────────────────────────────────────────

    @Test
    fun `cekme kendi agac ve paylasim kaynaklarini union ile birlestirir`() {
        paylasimliProjeYaz(pid = "p1", lab = "LABX", proje = "PRJX")
        drive.klasorEkle("LABX", "paylasim-lab", null)
        drive.klasorEkle("PRJX", "paylasim-p1", null)

        // Yerel kayitlar: ayni eid eski damgali + yalniz yerelde kalan kayit
        val eid = "1".repeat(32)
        InventoryStore.dosyayaYaz(
            InventoryStore.hedefYolu("lab"),
            listOf(
                yerelKayit(eid, "Yerel", guncelleme = "2026-01-01T00:00:00"),
                yerelKayit("5".repeat(32), "YerelKalan"),
            ),
        )
        // Yerel proje hedefi mevcut olsun ki kendi agactaki `projeler/p1` de cekilebilsin
        InventoryStore.ekle(mapOf("ad" to "YerelProje", "miktar" to 1.0, "birim" to "adet"), "p1")

        val envKok = drive.klasorYolOlustur("envanter")
        val kendiLab = drive.klasorYolOlustur("envanter", "lab")
        val kendiP1 = drive.klasorYolOlustur("envanter", "projeler", "p1")
        assertEquals(envKok, runBlocking { drive.findFileByName("envanter", "KOK_BEN") })

        // Uzak kaynaklar (farkli eid'ler → ikisi de kalmali)
        drive.dosyaYaz(
            kendiLab,
            "envanter.json",
            uzakJson(listOf(yerelKayit(eid, "Uzak", guncelleme = "2099-01-01T00:00:00", miktar = 9.0))),
        )
        drive.dosyaYaz(kendiP1, "envanter.json", uzakJson(listOf(yerelKayit("3".repeat(32), "KendiProje", "proje"))))
        drive.dosyaYaz("LABX", "envanter.json", uzakJson(listOf(yerelKayit("2".repeat(32), "PaylasimLab"))))
        drive.dosyaYaz("PRJX", "envanter.json", uzakJson(listOf(yerelKayit("4".repeat(32), "PaylasimProje", "proje"))))

        val degisti = runBlocking { repo.syncInventoryFromDrive() }
        assertTrue(degisti)

        val tum = InventoryStore.tumunuOku()
        // LWW: ayni eid → yeni damga kazanir
        assertEquals("Uzak", tum[eid]!!["ad"])
        assertEquals(9.0, tum[eid]!!["miktar"] as Double, 0.0)
        // Union: farkli id'lerin hepsi + yerelde kalan kayitlar
        assertEquals("KendiProje", tum["3".repeat(32)]!!["ad"])
        assertEquals("PaylasimLab", tum["2".repeat(32)]!!["ad"])
        assertEquals("PaylasimProje", tum["4".repeat(32)]!!["ad"])
        assertEquals("YerelKalan", tum["5".repeat(32)]!!["ad"])
        assertEquals("YerelProje", tum.values.single { it["ad"] == "YerelProje" }["ad"])
        // Kapsam eslesmesi: paylasim proje kaydi proje hedefine yazildi
        assertEquals("projeler/p1", tum["4".repeat(32)]!!["kaynak"])
        assertEquals("proje", tum["4".repeat(32)]!!["kapsam"])
    }

    @Test
    fun `eski damgali uzak kayit yerelde kazanmaz`() {
        val kendiLab = drive.klasorYolOlustur("envanter", "lab")
        val eid = "a".repeat(32)
        InventoryStore.dosyayaYaz(
            InventoryStore.hedefYolu("lab"),
            listOf(yerelKayit(eid, "YeniYerel", miktar = 7.0, guncelleme = "2026-06-01T00:00:00")),
        )
        drive.dosyaYaz(
            kendiLab,
            "envanter.json",
            uzakJson(listOf(yerelKayit(eid, "EskiUzak", miktar = 1.0, guncelleme = "2020-01-01T00:00:00"))),
        )

        runBlocking { repo.syncInventoryFromDrive() }

        val kayit = InventoryStore.tumunuOku()[eid]!!
        assertEquals("YeniYerel", kayit["ad"])
        assertEquals(7.0, kayit["miktar"] as Double, 0.0)
    }

    @Test
    fun `tombstone uzak kaynaktan yerelde yayilir`() {
        val kendiLab = drive.klasorYolOlustur("envanter", "lab")
        val eid = "b".repeat(32)
        InventoryStore.dosyayaYaz(InventoryStore.hedefYolu("lab"), listOf(yerelKayit(eid, "Silinen")))
        val uzak = yerelKayit(eid, "Silinen", guncelleme = "2099-01-01T00:00:00").toMutableMap()
        uzak["silindi"] = "2099-01-01T00:00:00"
        drive.dosyaYaz(kendiLab, "envanter.json", uzakJson(listOf(uzak)))

        runBlocking { repo.syncInventoryFromDrive() }

        assertTrue(
            "Tombstone yerelde yayilmali",
            InventoryStore.tumunuOku(silinmis = true)[eid]!!.containsKey("silindi"),
        )
        assertFalse(InventoryStore.tumunuOku().containsKey(eid))
    }

    @Test
    fun `paylasim kaynagi indirilemezse diger kaynaklar yine birlesir`() {
        paylasimliProjeYaz(pid = "p1", lab = "LABX", proje = "PRJX")
        drive.klasorEkle("LABX", "paylasim-lab", null)
        drive.klasorEkle("PRJX", "paylasim-p1", null)
        val kendiLab = drive.klasorYolOlustur("envanter", "lab")
        drive.dosyaYaz(kendiLab, "envanter.json", uzakJson(listOf(yerelKayit("c".repeat(32), "Kendi"))))
        drive.dosyaYaz("LABX", "envanter.json", uzakJson(listOf(yerelKayit("d".repeat(32), "Paylasim"))))
        // Paylasim kaynaginin indirmesi patlar
        drive.indirmeHataIdsi = drive.dosyaIdsi("LABX")

        runBlocking { repo.syncInventoryFromDrive() }

        val tum = InventoryStore.tumunuOku()
        assertEquals("Kendi", tum["c".repeat(32)]!!["ad"])
        assertFalse("Hatali paylasim kaynagi atlanmali", tum.containsKey("d".repeat(32)))
    }

    // ── 3. esitleEnvanter hata dayanikliligi ─────────────────────────────────

    @Test
    fun `iki yon de basariliysa son esitleme damgalanir`() {
        InventoryStore.ekle(mapOf("ad" to "Lab Kalem", "miktar" to 4.0, "birim" to "adet"), "lab")

        val sonuc = runBlocking { repo.esitleEnvanter() }

        assertTrue(sonuc)
        val durum = repo.envanterDurum()
        assertFalse(durum.offline)
        assertNotNull("Tam esitlemede sonEsitleme damgalanmali", durum.sonEsitleme)
        assertFalse(durum.senkron)
    }

    @Test
    fun `cekme hatasinda yine de yukleme yapilir kismi basari offline degildir`() {
        val kendiLab = drive.klasorYolOlustur("envanter", "lab")
        drive.dosyaYaz(kendiLab, "envanter.json", uzakJson(listOf(yerelKayit("e".repeat(32), "Uzak"))))
        // Uzak dosya var ama indirilemiyor → cekme hatasi
        drive.indirmeHataIdsi = drive.dosyaIdsi(kendiLab)

        InventoryStore.ekle(mapOf("ad" to "Lab Defter", "miktar" to 2.0, "birim" to "adet"), "lab")

        val sonuc = runBlocking { repo.esitleEnvanter() }

        assertTrue("Yukleme basariliysa esitleme true donmeli", sonuc)
        val durum = repo.envanterDurum()
        assertFalse("Kismi basari offline sayilmaz", durum.offline)
        assertNull("sonEsitleme yalnizca tam esitlemede damgalanir", durum.sonEsitleme)
        assertFalse(durum.senkron)
        // Yukleme gerceklesti: kendi lab klasorunde local icerik var
        assertTrue(drive.klasorIcerigi(kendiLab)!!.contains("Lab Defter"))
    }

    @Test
    fun `iki yon de basarisizsa offline isaretlenir`() {
        val kendiLab = drive.klasorYolOlustur("envanter", "lab")
        drive.dosyaYaz(kendiLab, "envanter.json", uzakJson(listOf(yerelKayit("f".repeat(32), "Uzak"))))
        drive.indirmeHataTumu = true
        drive.yazimBasarisiz = true

        InventoryStore.ekle(mapOf("ad" to "Lab Sop", "miktar" to 1.0, "birim" to "adet"), "lab")

        val sonuc = runBlocking { repo.esitleEnvanter() }

        assertFalse(sonuc)
        val durum = repo.envanterDurum()
        assertTrue(durum.offline)
        assertNull(durum.sonEsitleme)
        assertFalse(durum.senkron)
    }

    @Test
    fun `paylasim hedefi localde icerik yoksa atlanir`() {
        paylasimliProjeYaz(pid = "p1", lab = "LABX", proje = "PRJX")
        drive.klasorEkle("LABX", "paylasim-lab", null)
        drive.klasorEkle("PRJX", "paylasim-p1", null)
        InventoryStore.ekle(mapOf("ad" to "Lab Sadece", "miktar" to 1.0, "birim" to "g"), "lab")

        val sonuc = runBlocking { repo.syncInventoryToDrive() }

        // LABX (lab icerigi var) yazildi; PRJX atlandi (proje hedefi localde yok)
        assertNotNull(drive.klasorIcerigi("LABX"))
        assertNull(drive.klasorIcerigi("PRJX"))
        assertEquals(2, sonuc.toplam) // kendi lab + LABX
        assertEquals(2, sonuc.basarili)
    }

    // ── 4. Ref okuma ─────────────────────────────────────────────────────────

    @Test
    fun `envanterPaylasimRefleri okunamayan dosyayi atlar digerini okur`() {
        paylasimliProjeYaz(pid = "p2", lab = "LAB2", proje = "PRJ2", kok = "KOK2")
        File(projectsDir, "LM_Project_bozuk.json").writeText("{bozuk", Charsets.UTF_8)
        File(projectsDir, "LM_Project_kilitli.json.enc").writeText("cipher", Charsets.UTF_8)

        val refler = repo.envanterPaylasimRefleri()

        assertEquals(1, refler.size)
        assertEquals("p2", refler[0].pid)
        assertEquals("LAB2", refler[0].labKlasorId)
        assertEquals("PRJ2", refler[0].projeKlasorId)
        assertEquals("KOK2", refler[0].envanterKokId)
    }

    @Test
    fun `envanterPaylasimRefleri alan yoksa bos dondurur`() {
        File(projectsDir, "LM_Project_sade.json").writeText("""{"id":"sade","ad":"Sade"}""", Charsets.UTF_8)
        assertTrue(repo.envanterPaylasimRefleri().isEmpty())
    }

    @Test
    fun `envanterPaylasimRefleri projects dir yoksa patlamaz`() {
        assertTrue(projectsDir.deleteRecursively())
        assertTrue(repo.envanterPaylasimRefleri().isEmpty())
    }

    @Test
    fun `masaustunden girilen proje envanteri yerelde hedef yokken de alt klasor kesfiyle cekilir`() {
        // Yerelde p_masaustu icin hicbir envanter.json dosyasi yok
        val masaustuP1 = drive.klasorYolOlustur("envanter", "projeler", "p_masaustu")
        val eid = "9".repeat(32)
        val kayit = yerelKayit(eid, "Masaustu Pipet", "proje").toMutableMap().apply {
            put("proje_ids", listOf("p_masaustu"))
        }
        drive.dosyaYaz(masaustuP1, "envanter.json", uzakJson(listOf(kayit)))

        val degisti = runBlocking { repo.syncInventoryFromDrive() }
        assertTrue("Alt klasor kesfiyle masaustu proje envanteri cekilmeli", degisti)

        val gorunur = EnvanterKayit.gorunurOlanlar("p_masaustu")
        assertEquals(1, gorunur.size)
        assertEquals("Masaustu Pipet", gorunur[0].ad)
    }

    @Test
    fun `eski surumden kalan sahte 0 baytlik envanter ve lab dosyalari gercek klasoru golgelemez`() {
        val envKok = drive.klasorYolOlustur("envanter")
        val gercekLab = drive.klasorYolOlustur("envanter", "lab")
        // Sahte 0-baytlik dosya "envanter" ve "lab" (eski uploadFile hatasi simulasyonu)
        drive.dosyaYaz("KOK_BEN", "envanter", "")
        drive.dosyaYaz(envKok, "lab", "")

        val eid = "7".repeat(32)
        drive.dosyaYaz(
            gercekLab,
            "envanter.json",
            uzakJson(listOf(yerelKayit(eid, "Masaustu Lab Aseton", "lab"))),
        )

        val degisti = runBlocking { repo.syncInventoryFromDrive() }
        assertTrue("Sahte dosyalar gercek lab klasorunu golgelememeli", degisti)
        val labListe = EnvanterKayit.labKayitlari()
        assertEquals(1, labListe.size)
        assertEquals("Masaustu Lab Aseton", labListe[0].ad)
    }

    @Test
    fun `shared_drive_folder_id icindeki envanter_ref json otomatik kesfedilip lab envanteri cekilir`() {
        // Proje DriveProjectSync ile kesfedilmis (henuz envanter_paylasim alani yok, ama shared_drive_folder_id var)
        File(projectsDir, "LM_Project_p_ortak.json").writeText(
            """{"id":"p_ortak","ad":"Ortak Proje","shared_drive_folder_id":"ORTAK_KLASOR"}""",
            Charsets.UTF_8,
        )
        drive.klasorEkle("ORTAK_KLASOR", "Ortak Proje", null)
        drive.klasorEkle("MASA_LAB_ID", "lab", null)
        drive.klasorEkle("MASA_PRJ_ID", "p_ortak", null)
        drive.dosyaYaz(
            "ORTAK_KLASOR",
            "envanter_ref.json",
            """{"proje_id":"p_ortak","lab_klasor_id":"MASA_LAB_ID","proje_klasor_id":"MASA_PRJ_ID"}""",
        )
        val eid = "8".repeat(32)
        drive.dosyaYaz(
            "MASA_LAB_ID",
            "envanter.json",
            uzakJson(listOf(yerelKayit(eid, "Paylasilan Lab Kloroform", "lab"))),
        )

        val degisti = runBlocking { repo.syncInventoryFromDrive() }
        assertTrue("envanter_ref.json otomatik okunup lab envanteri cekilmeli", degisti)
        val labListe = EnvanterKayit.labKayitlari()
        assertEquals(1, labListe.size)
        assertEquals("Paylasilan Lab Kloroform", labListe[0].ad)
    }
}

package com.labmate.app.logic

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.labmate.app.data.Project
import com.labmate.app.data.JsonExtras
import com.labmate.app.logic.preferences.SettingsManager
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 11 — profil (unvan / isim / ORCID / enstitü) testleri.
 *
 * Masaüstü kaynakları (salt okunur):
 * `ui/views/ayarlar.html:27-56`, `core/window.py:716-730`,
 * `export_tools.py:124-137 / 161-185`, `core/uyeler.py:2-19`,
 * `core/backend_web.py:1083-1089`.
 *
 * Masaüstü parite beklentileri `export_tools.py` bizzat çalıştırılarak
 * (`python3` + `LaTeXExporter`) üretilmiş ve aşağıya gömülmüştür.
 */
class UserProfileTest {

    @After
    fun temizle() {
        JsonExtras.forget(JsonExtras.PROJECT, "profil-kaynak")
        JsonExtras.forget(JsonExtras.PROJECT, "profil-uyeli")
        JsonExtras.forget(JsonExtras.PROJECT, "profil-yabanci")
        LatexManager.aktifProfil = null
    }

    // ── 1) displayName (core/window.py:716-730) ────────────────────────────

    @Test
    fun `displayName unvan ve isim birlesimi`() {
        assertEquals("Doç. Dr. Ayşe Yılmaz", displayName(UserProfile("Doç. Dr.", "Ayşe Yılmaz")))
        assertEquals("Dr. Mehmet Demir", displayName(UserProfile("Dr.", "  Mehmet Demir ")))
    }

    @Test
    fun `displayName sadece isim`() {
        assertEquals("Zeynep Kaya", displayName(UserProfile(title = "", name = "Zeynep Kaya")))
    }

    @Test
    fun `displayName bos profil null doner fallback cagiranda`() {
        assertNull(displayName(UserProfile()))
        assertNull(displayName(UserProfile(title = "   ", name = "  ")))
    }

    @Test
    fun `displayName ogrenci unvani`() {
        assertEquals("Öğrenci Ali Veli", displayName(UserProfile("Öğrenci", "Ali Veli")))
    }

    @Test
    fun `displayName sadece unvan window py paritesi`() {
        // window.py: `display_name = name.strip()` → boş; `if title:` → `"Dr."`
        assertEquals("Dr.", displayName(UserProfile(title = "Dr.", name = "")))
    }

    @Test
    fun `UNVANLAR masaustu select ile birebir`() {
        // ayarlar.html:27-40 → Seçiniz... + 8 değer
        assertEquals(
            listOf("", "Prof. Dr.", "Doç. Dr.", "Dr. Öğr. Üyesi", "Dr.", "Arş. Gör.", "Öğr. Gör.", "Uzm.", "Öğrenci"),
            UNVANLAR
        )
        assertEquals(9, UNVANLAR.size)
    }

    @Test
    fun `unvaniTemizle masaustu unvan on ekleri`() {
        assertEquals("Ayşe Yılmaz", unvaniTemizle("Doç. Dr. Ayşe Yılmaz"))
        assertEquals("Ali Veli", unvaniTemizle("Dr. Öğr. Üyesi Ali Veli"))
        assertEquals("Ali Veli", unvaniTemizle("Öğrenci Ali Veli"))
        assertEquals("Ali Veli", unvaniTemizle("Ali Veli"))
        assertEquals("", unvaniTemizle(""))
    }

    // ── 2) authorLatex (export_tools.py:161-185) ───────────────────────────

    @Test
    fun `authorLatex tum alanlar dolu`() {
        val profil = UserProfile(
            title = "Doç. Dr.",
            name = "Ayşe Yılmaz",
            orcid = "0000-0002-1825-0097",
            institute = "İstanbul Üniversitesi"
        )
        assertEquals(
            "Doç. Dr. Ayşe Yılmaz\\\\ İstanbul Üniversitesi\\\\ ORCID: 0000-0002-1825-0097",
            authorLatex(profil)
        )
    }

    @Test
    fun `authorLatex ogrenci unvani yazdirilmaz`() {
        assertEquals("Ali Veli", authorLatex(UserProfile("Öğrenci", "Ali Veli")))
        assertEquals(
            "Ali Veli\\\\ ODTÜ\\\\ ORCID: 0000-0001-5109-3700",
            authorLatex(UserProfile("Öğrenci", "Ali Veli", "0000-0001-5109-3700", "ODTÜ"))
        )
    }

    @Test
    fun `authorLatex enstitu ve orcid bosken ilgili satir yok`() {
        val profil = UserProfile(title = "Prof. Dr.", name = "Mehmet Demir")
        val satir = authorLatex(profil)!!
        assertEquals("Prof. Dr. Mehmet Demir", satir)
        assertFalse(satir.contains("ORCID"))
        assertFalse(satir.contains("\\\\"))
    }

    @Test
    fun `authorLatex ozel karakterler kacirilir`() {
        val profil = UserProfile(
            title = "Dr.",
            name = "Ayşe & Fatih_%_#1",
            orcid = "",
            institute = "Üni. #1 & Lab_%"
        )
        assertEquals(
            "Dr. Ayşe \\& Fatih\\_\\%\\_\\#1\\\\ Üni. \\#1 \\& Lab\\_\\%",
            authorLatex(profil)
        )
    }

    @Test
    fun `authorLatex bos profil null doner`() {
        // Masaüstünde `authors_list` boş kaldığında `"Belirtilmemiş"` yazar;
        // Android'de profil yoksa satır üretilmez ve LatexManager eski sabitini
        // ("LabMate Araştırmacısı") kullanır — davranış değişmez.
        assertNull(authorLatex(UserProfile()))
        assertNull(authorLatex(UserProfile(title = "  ", name = " ")))
    }

    // ── 3) ORCID ───────────────────────────────────────────────────────────

    @Test
    fun `isValidOrcid gecerli bicim`() {
        assertTrue(isValidOrcid("0000-0002-1825-0097"))
        assertTrue(isValidOrcid("0000-0000-0000-0000"))
        assertTrue(isValidOrcid(" 0000-0001-5109-3700 "))
    }

    @Test
    fun `isValidOrcid gecersiz bicim`() {
        assertFalse(isValidOrcid(""))
        assertFalse(isValidOrcid("0000000218250097"))
        assertFalse(isValidOrcid("0000-0002-1825-009"))
        assertFalse(isValidOrcid("abcd-0000-0000-0000-00"))
        assertFalse(isValidOrcid("0000 0002 1825 0097"))
        // Kaydı engellemez: davranış ProfileScreen'de sınanır (uyarı yalnızca metin).
    }

    @Test
    fun `orcidChecksumGecerli ornek kimlik dogrulamasi`() {
        assertTrue(orcidChecksumGecerli("0000-0002-1825-0097"))
        assertFalse(orcidChecksumGecerli("0000-0002-1825-0098"))
        assertFalse(orcidChecksumGecerli("0000-0000-0000-00"))
        assertFalse(orcidChecksumGecerli(""))
    }

    // ── 4) Masaüstü parite (export_tools.py çalıştırılarak üretildi) ────────

    @Test
    fun `masaustu parite tam profil`() {
        // python3: author_line({"title":"Doç. Dr.","name":"Ayşe Yılmaz",
        //   "orcid":"0000-0002-1825-0097","institute":"İstanbul Üniversitesi"})
        assertEquals(
            "Doç. Dr. Ayşe Yılmaz\\\\ İstanbul Üniversitesi\\\\ ORCID: 0000-0002-1825-0097",
            authorLatex(UserProfile("Doç. Dr.", "Ayşe Yılmaz", "0000-0002-1825-0097", "İstanbul Üniversitesi"))
        )
    }

    @Test
    fun `masaustu parite ogrenci profil`() {
        // python3: {"title":"Öğrenci","name":"Ali Veli","orcid":"","institute":""} → "Ali Veli"
        assertEquals("Ali Veli", authorLatex(UserProfile("Öğrenci", "Ali Veli", "", "")))
    }

    @Test
    fun `masaustu parite sadece unvanli isim`() {
        // python3: {"title":"Prof. Dr.","name":"Mehmet Demir","orcid":"","institute":""}
        assertEquals("Prof. Dr. Mehmet Demir", authorLatex(UserProfile("Prof. Dr.", "Mehmet Demir", "", "")))
        // python3: {"title":"","name":"Zeynep Kaya",...} → "Zeynep Kaya"
        assertEquals("Zeynep Kaya", authorLatex(UserProfile("", "Zeynep Kaya", "", "")))
    }

    @Test
    fun `masaustu parite ozel karakterli profil`() {
        // python3: {"title":"Dr.","name":"Ayşe & Fatih_%_#1","institute":"Üni. #1 & Lab_%"}
        assertEquals(
            "Dr. Ayşe \\& Fatih\\_\\%\\_\\#1\\\\ Üni. \\#1 \\& Lab\\_\\%",
            authorLatex(UserProfile("Dr.", "Ayşe & Fatih_%_#1", "", "Üni. #1 & Lab_%"))
        )
    }

    // ── 5) SettingsManager round-trip (backend_web.py:1083-1089 anahtarları) ─

    @Test
    fun `SettingsManager profil alanlari masaustu anahtarlariyla kaydedilir okunur`() {
        val magaza = linkedMapOf<String, Any?>()
        val editor = mockk<SharedPreferences.Editor>()
        every { editor.putString(any(), any()) } answers {
            magaza[firstArg()] = secondArg<String?>()
            editor
        }
        every { editor.apply() } just Runs
        val prefs = mockk<SharedPreferences>()
        every { prefs.edit() } returns editor
        every { prefs.getString(any(), any()) } answers {
            magaza[firstArg()] as? String ?: secondArg()
        }
        val context = mockk<Context>()
        every { context.getSharedPreferences(any(), any()) } returns prefs

        val settingsManager = SettingsManager(context)
        assertEquals(UserProfile(), settingsManager.profilOku())

        val yazilan = UserProfile("Doç. Dr.", "Ayşe Yılmaz", "0000-0002-1825-0097", "İstanbul Üniversitesi")
        settingsManager.profilYaz(yazilan)

        assertEquals(yazilan, settingsManager.profilOku())
        assertEquals(
            setOf("user_title", "user_name", "user_orcid", "user_institute"),
            magaza.keys
        )
        assertEquals("Doç. Dr.", magaza["user_title"])
        assertEquals("Ayşe Yılmaz", magaza["user_name"])
        assertEquals("0000-0002-1825-0097", magaza["user_orcid"])
        assertEquals("İstanbul Üniversitesi", magaza["user_institute"])

        settingsManager.profilYaz(UserProfile())
        assertEquals(UserProfile(), settingsManager.profilOku())
    }

    // ── 6) LatexManager yazar satırı ────────────────────────────────────────

    @Test
    fun `LatexManager profil yokken davranisi degismez`() {
        val proje = Project(id = "latex-bos", ad = "Deneme")
        LatexManager.aktifProfil = null
        assertTrue(LatexManager.generateLatex(proje).contains("\\author{LabMate Araştırmacısı}"))
    }

    @Test
    fun `LatexManager profil parametresi yazar satirina yansir`() {
        val proje = Project(id = "latex-profil", ad = "Deneme")
        val profil = UserProfile("Doç. Dr.", "Ayşe Yılmaz", "0000-0002-1825-0097", "İstanbul Üniversitesi")
        val tex = LatexManager.generateLatex(proje, profil)
        assertTrue(
            tex.contains(
                "\\author{Doç. Dr. Ayşe Yılmaz\\\\ İstanbul Üniversitesi\\\\ ORCID: 0000-0002-1825-0097}"
            )
        )
        assertFalse(tex.contains("\\author{LabMate Araştırmacısı}"))
    }

    @Test
    fun `LatexManager aktifProfil tek parametreli cagriyi besler`() {
        // ui/components/FileTab:168 imzası değişmeden profil alır (Faz 11 köprüsü).
        val proje = Project(id = "latex-aktif", ad = "Deneme")
        LatexManager.aktifProfil = UserProfile("Öğrenci", "Ali Veli", "", "ODTÜ")
        assertTrue(LatexManager.generateLatex(proje).contains("\\author{Ali Veli\\\\ ODTÜ}"))
        LatexManager.aktifProfil = null
        assertTrue(LatexManager.generateLatex(proje).contains("\\author{LabMate Araştırmacısı}"))
    }

    @Test
    fun `LatexManager ogrenci unvani yazar satirinda yok`() {
        val proje = Project(id = "latex-ogrenci", ad = "Deneme")
        val tex = LatexManager.generateLatex(proje, UserProfile("Öğrenci", "Ali Veli"))
        assertTrue(tex.contains("\\author{Ali Veli}"))
        assertFalse(tex.contains("Öğrenci"))
    }

    @Test
    fun `LatexManager uyeler ve arastirmacilari tam listeler ve lab defterini kendiliginden eklemez`() {
        val proje = Project(
            id = "latex-uyeler",
            ad = "Hücre Kültürü",
            labNotebook = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    com.labmate.app.data.NotebookEntry(
                        timestamp = "16.10.2026 12:00",
                        note = "🔓 dosya kilidi zorla kırıldı"
                    )
                )
            )
        )
        proje.setExtra(
            "uyeler",
            JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("ad", "Ayşe Yılmaz")
                    addProperty("unvan", "Doç. Dr.")
                })
                add(JsonObject().apply {
                    addProperty("ad", "Mehmet Demir")
                    addProperty("unvan", "Prof. Dr.")
                })
                add(JsonObject().apply {
                    addProperty("ad", "Zeynep Kaya")
                    addProperty("unvan", "Öğrenci")
                })
            }
        )
        val profil = UserProfile("Doç. Dr.", "Ayşe Yılmaz", "0000-0002-1825-0097", "İTÜ")
        val tex = LatexManager.generateLatex(proje, profil)
        assertTrue(
            tex.contains(
                "\\author{Doç. Dr. Ayşe Yılmaz\\\\ İTÜ\\\\ ORCID: 0000-0002-1825-0097 \\and Prof. Dr. Mehmet Demir \\and Zeynep Kaya}"
            )
        )
        assertFalse(tex.contains("Laboratuvar Not Defteri"))
        assertFalse(tex.contains("kilidi zorla kırıldı"))
    }

    // ── 7) Entegrasyon: profil adı → üyelik kapısı (Faz 10d) ────────────────

    @Test
    fun `profil adi doluyken uyelik kapisi hedef listesini genisletir`() {
        val kaynak = Project(id = "profil-kaynak", ad = "Kaynak")
        val uyeli = Project(id = "profil-uyeli", ad = "Üyeli")
        uyeli.setExtra(
            "uyeler",
            JsonArray().apply {
                add(
                    JsonObject().apply {
                        addProperty("ad", "Dr. Ayşe Yılmaz")
                        addProperty("unvan", "Doç. Dr.")
                        addProperty("email", "")
                        addProperty("rol", "member")
                    }
                )
            }
        )
        val yabanci = Project(id = "profil-yabanci", ad = "Yabancı")
        yabanci.setExtra(
            "uyeler",
            JsonArray().apply {
                add(
                    JsonObject().apply {
                        addProperty("ad", "Veli Kaya")
                        addProperty("rol", "member")
                    }
                )
            }
        )
        val tumProjeler = listOf(kaynak, uyeli, yabanci)

        // Profil boşken kimlik adı da boş → kapı kapalı (Faz 10d davranışı).
        assertTrue(kopyalanabilirProjeler(tumProjeler, kaynak.id, ProfileIdentity()).isEmpty())

        // Profil dolu → ViewModel `kendiAdim` ünvanı temizleyip kimliğe verir.
        val profil = UserProfile(title = "Doç. Dr.", name = "Ayşe Yılmaz")
        val kimlik = ProfileIdentity(ad = unvaniTemizle(displayName(profil)!!), email = "")
        assertEquals("Ayşe Yılmaz", kimlik.ad)

        val hedefler = kopyalanabilirProjeler(tumProjeler, kaynak.id, kimlik)
        assertEquals(listOf("profil-uyeli"), hedefler.map { it.id })
    }

    // ── 8) Faz 12a güvenlik düzeltmeleri ────────────────────────────────────

    @Test
    fun `escLatex tersbaktisi kacirir ve ikinci kez kacirma yapmaz`() {
        // Tersbaktış → ham LaTeX komut enjeksiyonu (`\input{/etc/passwd}`) kapalı.
        assertEquals("\\textbackslash{}input\\{tanim\\}", escLatex("\\input{tanim}"))
        // Tek geçişli: eklenen kaçış `{`/`}`'leri sonraki kuralla tekrar kaçurmaz.
        assertEquals("a\\textbackslash{}b\\{c\\}d", escLatex("a\\b{c}d"))
        // Parite karakterleri değişmez (yalnız `\` eklenir).
        assertEquals("\\&\\%\\$\\#\\_", escLatex("&%$#_"))
    }

    @Test
    fun `profilYaz alanlari uzunlukla sinirlanir`() {
        val magaza = linkedMapOf<String, Any?>()
        val editor = mockk<SharedPreferences.Editor>()
        every { editor.putString(any(), any()) } answers {
            magaza[firstArg()] = secondArg<String?>()
            editor
        }
        every { editor.apply() } just Runs
        val prefs = mockk<SharedPreferences>()
        every { prefs.edit() } returns editor
        every { prefs.getString(any(), any()) } answers {
            magaza[firstArg()] as? String ?: secondArg()
        }
        val context = mockk<Context>()
        every { context.getSharedPreferences(any(), any()) } returns prefs

        val settingsManager = SettingsManager(context)
        settingsManager.profilYaz(
            UserProfile(
                title = "x".repeat(MAX_UNVAN + 40),
                name = "y".repeat(MAX_ISIM + 500),
                orcid = "z".repeat(MAX_ORCID + 40),
                institute = "w".repeat(MAX_ENSTITU + 500)
            )
        )

        val okunan = settingsManager.profilOku()
        assertEquals(MAX_UNVAN, okunan.title.length)
        assertEquals(MAX_ISIM, okunan.name.length)
        assertEquals(MAX_ORCID, okunan.orcid.length)
        assertEquals(MAX_ENSTITU, okunan.institute.length)
    }

    // ── 7) Drive profil senkron şema paritesi ───────────────────────────────

    @Test
    fun `drive profil json semasini masaustu ayarlar ve web payload formatinda ayristirir`() {
        val desktopAyarlarJson = """
            {
                "user_title": "Prof. Dr.",
                "user_name": "Canan Dağdeviren",
                "user_orcid": "0000-0002-1825-0097",
                "user_institute": "MIT Media Lab"
            }
        """.trimIndent()
        val json = com.google.gson.JsonParser.parseString(desktopAyarlarJson).asJsonObject
        val title = json.get("user_title")?.asString ?: json.get("title")?.asString.orEmpty()
        val name = json.get("user_name")?.asString ?: json.get("name")?.asString.orEmpty()
        val orcid = json.get("user_orcid")?.asString ?: json.get("orcid")?.asString.orEmpty()
        val institute = json.get("user_institute")?.asString ?: json.get("institute")?.asString.orEmpty()

        val profil = UserProfile(title, name, orcid, institute)
        assertEquals("Prof. Dr.", profil.title)
        assertEquals("Canan Dağdeviren", profil.name)
        assertEquals("0000-0002-1825-0097", profil.orcid)
        assertEquals("MIT Media Lab", profil.institute)
    }

    @Test
    fun `drive profil json semasini web profile formati ile ayristirir`() {
        val webProfileJson = """
            {
                "title": "Doç. Dr.",
                "name": "Mehmet Öz",
                "orcid": "0000-0001-2345-6789",
                "institute": "Columbia University"
            }
        """.trimIndent()
        val json = com.google.gson.JsonParser.parseString(webProfileJson).asJsonObject
        val title = json.get("user_title")?.asString ?: json.get("title")?.asString.orEmpty()
        val name = json.get("user_name")?.asString ?: json.get("name")?.asString.orEmpty()
        val orcid = json.get("user_orcid")?.asString ?: json.get("orcid")?.asString.orEmpty()
        val institute = json.get("user_institute")?.asString ?: json.get("institute")?.asString.orEmpty()

        val profil = UserProfile(title, name, orcid, institute)
        assertEquals("Doç. Dr.", profil.title)
        assertEquals("Mehmet Öz", profil.name)
        assertEquals("0000-0001-2345-6789", profil.orcid)
        assertEquals("Columbia University", profil.institute)
    }
}

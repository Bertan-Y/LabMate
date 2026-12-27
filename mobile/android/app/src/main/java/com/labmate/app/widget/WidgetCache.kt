package com.labmate.app.widget

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.labmate.app.data.Project
import com.labmate.app.data.TodoItem
import com.labmate.app.data.normalize
import com.labmate.app.logic.AssignNormalize
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class WidgetGorev(
    @SerializedName("gorevId") val gorevId: String,
    @SerializedName("gorevAdi") val gorevAdi: String,
    @SerializedName("projeAdi") val projeAdi: String,
    @SerializedName("projeId") val projeId: String,
    @SerializedName("bitisTarihi") val bitisTarihi: String?,
    @SerializedName("tamamlandi") val tamamlandi: Boolean,
    @SerializedName("atanan") val atanan: String,
    @SerializedName("experimentId") val experimentId: String? = null,
    @SerializedName("deneyAdi") val deneyAdi: String? = null
)

data class WidgetProje(
    @SerializedName("id") val id: String,
    @SerializedName("ad") val ad: String
)

data class WidgetCacheData(
    @SerializedName("gorevler") val gorevler: List<WidgetGorev> = emptyList(),
    @SerializedName("projeler") val projeler: List<WidgetProje> = emptyList(),
    @SerializedName("sonGuncelleme") val sonGuncelleme: String = ""
)

/**
 * Ana ekran widget'lari icin hafif onbellek: uygulama sureci bellekte
 * cozulmus proje/gorev verisini `filesDir/widget_cache.json` dosyasina yazar;
 * widget'lar ayri surecte yalnizca bu dosyayi okur (.enc okuyamaz).
 */
object WidgetCache {
    const val DOSYA_ADI = "widget_cache.json"
    const val VARSAYILAN_SATIR = 4

    private val gson = Gson()
    private val TARIH_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    fun build(
        projeler: List<Project>,
        kullaniciEposta: String?,
        profilAdi: String? = null,
    ): WidgetCacheData {
        val gorevler = ArrayList<WidgetGorev>()
        val projeListesi = ArrayList<WidgetProje>()
        val temizProfil = profilAdi?.trim().orEmpty()
        for (proje in projeler) {
            if (!proje.isReadable) continue
            projeListesi.add(WidgetProje(proje.id, proje.ad))
            val uyeAdim = AssignNormalize.kendiAdim(proje, kullaniciEposta)
            val etkinAdim = uyeAdim.ifEmpty { temizProfil }
            for (gorev in proje.todoList) {
                if (gorev.taskStatus.equals("CANCELLED", ignoreCase = true)) continue
                if (!banaAitMi(gorev, etkinAdim, kullaniciEposta, temizProfil)) continue
                val expId = gorev.experimentId?.takeIf { it.isNotBlank() }
                val expAd = expId?.let { eid -> proje.experiments.find { it.id == eid }?.ad }
                gorevler.add(
                    WidgetGorev(
                        gorevId = gorev.id,
                        gorevAdi = gorev.task,
                        projeAdi = proje.ad,
                        projeId = proje.id,
                        bitisTarihi = gorev.planDate?.takeIf { it.isNotBlank() } ?: gorev.dueDate ?: gorev.date,
                        tamamlandi = gorev.done,
                        atanan = AssignNormalize.listeGorunumu(
                            AssignNormalize.atamaKaynagi(gorev),
                            etkinAdim
                        ),
                        experimentId = expId,
                        deneyAdi = expAd
                    )
                )
            }
        }
        return WidgetCacheData(gorevler, projeListesi, Instant.now().toString())
    }

    /**
     * Gorev kullaniciya ait mi: `assigned_to` oncelikli; bos varsayan durumda
     * `assignee` metni; "Araştırmacı"/"Belirtilmedi" varsayilani HERKESE aciktir.
     * Eslesme e-posta, e-postanin yerel kismi, proje uyesi adi (kendiAdim) ve
     * kullanici profil adi (profilAdi) ile yapilir.
     */
    fun banaAitMi(
        gorev: TodoItem,
        kendiAdim: String,
        kullaniciEposta: String?,
        profilAdi: String? = null,
    ): Boolean {
        val adaylar = AssignNormalize.gorevAdlari(AssignNormalize.atamaKaynagi(gorev), kendiAdim)
        if (adaylar.isEmpty()) return true
        if (adaylar.all { it == "Araştırmacı" || it == AssignNormalize.BELIRTILMEDI || it == "Ben" }) return true
        val email = kullaniciEposta?.trim().orEmpty()
        val yerel = email.substringBefore('@').trim()
        val pAdi = profilAdi?.trim().orEmpty()
        return adaylar.any { ad ->
            ad.equals("Ben", ignoreCase = true) ||
                (email.isNotEmpty() && ad.contains(email, ignoreCase = true)) ||
                (yerel.isNotEmpty() && AssignNormalize.adEslesir(ad, yerel)) ||
                (email.isNotEmpty() && AssignNormalize.adEslesir(ad, email)) ||
                (kendiAdim.isNotEmpty() && AssignNormalize.adEslesir(ad, kendiAdim)) ||
                (pAdi.isNotEmpty() && AssignNormalize.adEslesir(ad, pAdi))
        }
    }

    /** Widget gosterimi: tamamlanmamis gorevler, bitis tarihine gore artan; tarihsiz en sona. */
    fun widgetGorevleri(veri: WidgetCacheData): List<WidgetGorev> =
        veri.gorevler
            .filter { !it.tamamlandi }
            .sortedWith(
                compareBy<WidgetGorev> { tarihAnahtari(it.bitisTarihi) }
                    .thenBy { it.gorevAdi.lowercase() }
            )

    /**
     * "Bugün" widget'ı için YALNIZCA kullanıcıya atanmış deney programı (haftalık deney planlayıcı)
     * kalemlerini döner (`experimentId` dolu olanlar; normal proje to-do görevleri hariç tutulur).
     */
    fun widgetDeneyProgramlari(veri: WidgetCacheData, bugunTarih: LocalDate = LocalDate.now()): List<WidgetGorev> {
        val bugunStr = try {
            bugunTarih.format(TARIH_FORMAT)
        } catch (_: Exception) { "" }
        val bugunIso = bugunTarih.toString()

        val tumDeneyProgrami = veri.gorevler
            .filter { !it.tamamlandi && !it.experimentId.isNullOrBlank() }
            .sortedWith(
                compareBy<WidgetGorev> { tarihAnahtari(it.bitisTarihi) }
                    .thenBy { it.gorevAdi.lowercase() }
            )

        val bugunkuler = tumDeneyProgrami.filter { g ->
            g.bitisTarihi == bugunStr || g.bitisTarihi == bugunIso
        }
        return bugunkuler.ifEmpty { tumDeneyProgrami.take(5) }
    }

    fun widgetProjeleri(veri: WidgetCacheData): List<WidgetProje> = veri.projeler

    fun serilestir(veri: WidgetCacheData): String = gson.toJson(veri)

    fun coz(json: String?): WidgetCacheData? {
        if (json.isNullOrBlank()) return null
        return try {
            gson.fromJson(json, WidgetCacheData::class.java)
        } catch (e: Exception) {
            null
        }
    }

    fun yazIcerik(context: Context, veri: WidgetCacheData) {
        val dizin = context.filesDir ?: return
        if (!dizin.isDirectory) return
        val gecici = File(dizin, "$DOSYA_ADI.tmp")
        val hedef = File(dizin, DOSYA_ADI)
        try {
            gecici.writeText(serilestir(veri))
            if (hedef.exists()) hedef.delete()
            gecici.renameTo(hedef)
        } catch (e: Exception) {
            gecici.delete()
        }
    }

    fun okuIcerik(context: Context): WidgetCacheData? {
        val dizin = context.filesDir ?: return null
        if (!dizin.isDirectory) return null
        val dosya = File(dizin, DOSYA_ADI)
        val mevcut = if (dosya.isFile) {
            try {
                coz(dosya.readText())
            } catch (e: Exception) {
                null
            }
        } else {
            null
        }
        if (mevcut != null && mevcut.projeler.isNotEmpty()) {
            return mevcut
        }
        // Soğuk başlangıç (cold-start) yedek okuması: widget ana ekrana ilk eklendiğinde
        // veya önbellek henüz oluşturulmadığında `projects/LM_Project_*.json` düz metin
        // dosyalarından önbelleği doğrudan kur.
        val yedek = disktekiProjelerdenKur(context, dizin)
        if (yedek != null && yedek.projeler.isNotEmpty()) {
            yazIcerik(context, yedek)
            return yedek
        }
        return mevcut
    }

    private fun disktekiProjelerdenKur(context: Context, filesDir: File): WidgetCacheData? {
        val projectsDir = File(filesDir, "projects")
        if (!projectsDir.isDirectory) return null
        val dosyalar = projectsDir.listFiles { _, name ->
            name.startsWith("LM_Project_") && name.endsWith(".json")
        } ?: return null
        if (dosyalar.isEmpty()) return null
        val projeler = ArrayList<Project>()
        for (f in dosyalar.sortedByDescending { it.lastModified() }) {
            try {
                val ham = f.readText()
                if (!ham.trimStart().startsWith("{")) continue
                val tree = com.google.gson.JsonParser.parseString(ham).asJsonObject
                com.labmate.app.data.DesktopBridge.preParseNormalize(tree)
                val p = gson.fromJson(tree, Project::class.java)?.normalize()
                if (p != null && p.id.isNotBlank()) {
                    com.labmate.app.data.captureUnknownFields(p, tree)
                    projeler.add(p)
                }
            } catch (_: Exception) {
            }
        }
        if (projeler.isEmpty()) return null
        val profilAdi = runCatching {
            com.labmate.app.logic.unvaniTemizle(
                com.labmate.app.logic.displayName(
                    com.labmate.app.logic.preferences.SettingsManager(context).profilOku()
                ) ?: ""
            )
        }.getOrNull()
        return build(projeler, null, profilAdi)
    }

    private fun tarihAnahtari(deger: String?): Long =
        try {
            LocalDate.parse(deger, TARIH_FORMAT).toEpochDay()
        } catch (e: Exception) {
            Long.MAX_VALUE
        }
}

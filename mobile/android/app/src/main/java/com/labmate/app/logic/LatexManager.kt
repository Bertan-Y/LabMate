package com.labmate.app.logic

import com.labmate.app.data.Project
import java.io.File
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * LaTeX Export and Citation Management Module
 * Compatible with the Desktop version (Python) JSON structure.
 */
object LatexManager {

    /**
     * Faz 11 — LaTeX'e aktarımda kullanılacak aktif profil.
     *
     * `LabMateViewModel` açılışta ve profil kaydedilince günceller; böylece
     * `generateLatex(project)` imzası (ve `ui/components/FileTab` çağrı noktası)
     * değişmeden `\author{...}` satırına yansır. `null` → davranış eskisi gibidir.
     */
    @Volatile
    var aktifProfil: UserProfile? = null

    /**
     * Masaüstü `export_tools.py:153-216` yazarlar (`\author{...}`) üretimi:
     * - Aktif profil (`profile`), proje `uyeler` listesi, `arastirmacilar` metni ve `ortaklar`
     *   listesini birleştirir.
     * - Normalize edilmiş isimlerle (`AssignNormalize.adNorm`) mükerrer kayıtları önler ve
     *   `"Ben"` yer tutucusunu atlar.
     * - Hiçbir araştırmacı/profil yoksa `"LabMate Araştırmacısı"` döner.
     */
    fun authorLine(project: Project, profile: UserProfile? = aktifProfil): String {
        val extras = project.getExtra()
        val uyelerArr = extras["uyeler"]?.takeIf { it.isJsonArray }?.asJsonArray
        val uyeler: List<Pair<String, String>> = uyelerArr?.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val ad = obj.get("ad")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (ad.isEmpty()) return@mapNotNull null
            val unvan = obj.get("unvan")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            ad to unvan
        } ?: emptyList()

        val uyeNormler: Set<String> = uyeler
            .mapNotNull { (ad, _) -> AssignNormalize.adNorm(ad).takeIf { n -> n.isNotEmpty() } }
            .toSet()

        val kendiNorm = profile?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { AssignNormalize.adNorm(it) } ?: ""
        val profilVar = profile != null && (profile.name.isNotBlank() || profile.title.isNotBlank())
        val kendiUyede = uyeler.isNotEmpty() && kendiNorm.isNotEmpty() && kendiNorm in uyeNormler

        val authorsList = mutableListOf<String>()
        val eklenenNorm = mutableSetOf<String>()

        // 1. Kendi profilimiz (üyelerde yoksa en başa ekle; üyelerde varsa üye sırasıyla eklenecek)
        if (profilVar && !kendiUyede && profile != null) {
            authorLatex(profile)?.let { authorsList.add(it) }
            if (kendiNorm.isNotEmpty()) {
                eklenenNorm.add(kendiNorm)
            }
        }

        // 2. Üyeler listesi (varsa birincil kaynak)
        if (uyeler.isNotEmpty()) {
            for ((uAd, uUnvan) in uyeler) {
                val nrm = AssignNormalize.adNorm(uAd)
                if (nrm.isNotEmpty() && !eklenenNorm.add(nrm)) continue
                if (profile != null && profile.name.isNotBlank() && kendiNorm.isNotEmpty() && nrm == kendiNorm) {
                    val adRaw = unvaniTemizle(uAd.trim()).ifEmpty { profile.name.trim() }
                    val canli = profile.title.trim()
                    val birlesik = UserProfile(
                        title = canli,
                        name = adRaw,
                        orcid = profile.orcid,
                        institute = profile.institute
                    )
                    authorLatex(birlesik)?.let { authorsList.add(it) }
                } else {
                    val adTemiz = unvaniTemizle(uAd.trim())
                    if (adTemiz.isEmpty()) continue
                    val unvan = uUnvan.trim()
                    val tam = if (unvan.isEmpty() || unvan.lowercase(java.util.Locale.ROOT) == "öğrenci") {
                        adTemiz
                    } else {
                        "$unvan $adTemiz"
                    }
                    authorsList.add(escLatex(tam))
                }
            }
        } else {
            // 3. Yedek: serbest metin `arastirmacilar` + `ortaklar`
            val hamAdaylar = mutableListOf<String>()
            val arastirmacilarStr = extras["arastirmacilar"]
                ?.takeIf { it.isJsonPrimitive }
                ?.asString
                .orEmpty()
            if (arastirmacilarStr.isNotBlank()) {
                hamAdaylar.addAll(arastirmacilarStr.split(","))
            }
            hamAdaylar.addAll(project.ortaklar)

            for (aday in hamAdaylar) {
                val r = aday.trim()
                if (r.isEmpty()) continue
                val nrm = AssignNormalize.adNorm(r)
                if (nrm == "ben" || (nrm.isNotEmpty() && !eklenenNorm.add(nrm))) continue
                val temiz = unvaniTemizle(r)
                val kucuk = r.lowercase(java.util.Locale.ROOT)
                val gosterim = if (kucuk.startsWith("öğrenci ")) temiz else r
                if (gosterim.isNotEmpty()) {
                    authorsList.add(escLatex(gosterim))
                }
            }
        }

        return if (authorsList.isNotEmpty()) {
            authorsList.joinToString(" \\and ")
        } else {
            "LabMate Araştırmacısı"
        }
    }

    /**
     * Converts project data into a valid academic LaTeX document
     * matching Desktop `export_tools.py:150-296`.
     *
     * @param profile Masaüstündeki profil (unvan/isim/ORCID/enstitü). Varsayılan
     * [aktifProfil]; hiçbir yazar yoksa yazar satırı `"LabMate Araştırmacısı"` olarak kalır.
     */
    fun generateLatex(project: Project, profile: UserProfile? = aktifProfil): String {
        val sb = StringBuilder()
        val extras = project.getExtra()

        // LaTeX Header (Desktop export_tools.py parity)
        sb.append("\\documentclass[12pt, a4paper]{article}\n")
        sb.append("\\usepackage[utf8]{inputenc}\n")
        sb.append("\\usepackage[T1]{fontenc}\n")
        sb.append("\\usepackage[turkish]{babel}\n")
        sb.append("\\usepackage{amsmath, amssymb}\n")
        sb.append("\\usepackage{graphicx}\n")
        sb.append("\\usepackage{booktabs}\n")
        sb.append("\\usepackage{natbib}\n")
        sb.append("\\usepackage{geometry}\n")
        sb.append("\\usepackage{hyperref}\n")
        sb.append("\\usepackage{enumitem}\n")
        sb.append("\\geometry{margin=2.5cm}\n")
        sb.append("\n")
        sb.append("\\title{${escapeLatex(project.ad.ifBlank { "Untitled Project" })}}\n")
        val yazar = authorLine(project, profile)
        sb.append("\\author{$yazar}\n")
        val tarih = project.baslangic.ifBlank { "\\today" }
        sb.append("\\date{${if (tarih == "\\today") tarih else escapeLatex(tarih)}}\n")
        sb.append("\n")
        sb.append("\\begin{document}\n\n")
        sb.append("\\maketitle\n\n")

        // Abstract (if generated_abstracts exists in project extras)
        val abstracts = extras["generated_abstracts"]?.takeIf { it.isJsonArray }?.asJsonArray
        if (abstracts != null && abstracts.size() > 0) {
            val latestAbs = abstracts.get(abstracts.size() - 1)
                ?.takeIf { it.isJsonObject }?.asJsonObject
                ?.get("content")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (latestAbs.isNotBlank()) {
                sb.append("\\begin{abstract}\n")
                sb.append(processContent(latestAbs)).append("\n")
                sb.append("\\end{abstract}\n\n")
            }
        }

        sb.append("\\section{Giriş}\n")
        val aciklama = extras["aciklama"]?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        if (aciklama.isNotEmpty()) {
            sb.append(processContent(aciklama)).append("\n\n")
        } else {
            sb.append("% Proje giriş metni buraya eklenecektir.\n\n")
        }

        // Materials and Methods (if generated_protocols exists in project extras)
        val genProtocols = extras["generated_protocols"]?.takeIf { it.isJsonArray }?.asJsonArray
        if (genProtocols != null && genProtocols.size() > 0) {
            sb.append("\\section{Materyal ve Yöntem}\n")
            for (el in genProtocols) {
                val pObj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val pTitle = pObj.get("title")?.takeIf { it.isJsonPrimitive }?.asString ?: "Deney Protokolü"
                val pContent = pObj.get("content")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                sb.append("\\subsection{${escapeLatex(pTitle)}}\n")
                sb.append(processContent(pContent)).append("\n\n")
            }
        }

        // Procedures Section (Prosedürler)
        if (project.procedures.isNotEmpty()) {
            sb.append("\\section{Prosedürler}\n")
            project.procedures.forEach { procedure ->
                sb.append("\\subsection{${escapeLatex(procedure.ad)}}\n")

                if (procedure.malzemeler.isNotEmpty()) {
                    sb.append("\\subsubsection*{Malzemeler}\n")
                    sb.append("\\begin{itemize}\n")
                    procedure.malzemeler.forEach { item ->
                        sb.append("  \\item ${escapeLatex(item.isim)}: ${escapeLatex(item.miktar)} ${escapeLatex(item.birim)}\n")
                    }
                    sb.append("\\end{itemize}\n")
                }

                if (procedure.adimlar.isNotBlank()) {
                    sb.append("\\subsubsection*{Adımlar}\n")
                    sb.append(processContent(procedure.adimlar))
                    sb.append("\n\n")
                } else if (procedure.protocolSteps.isNotEmpty()) {
                    sb.append("\\subsubsection*{Adımlar}\n")
                    sb.append("\\begin{enumerate}\n")
                    procedure.protocolSteps.forEach { step ->
                        val adimMetni = step.description.ifBlank { step.action }
                        sb.append("  \\item ${processContent(adimMetni)}\n")
                    }
                    sb.append("\\end{enumerate}\n\n")
                }
            }
        }

        // Protokol Sapmaları (Protocol Deviations)
        val tumSapmalar = project.experiments.flatMap { exp ->
            exp.sapmalar.map { it to exp.ad }
        }
        if (tumSapmalar.isNotEmpty()) {
            sb.append("\\section{Protokol Sapmaları (Protocol Deviations)}\n")
            sb.append("\\begin{table}[h!]\n\\centering\n")
            sb.append("\\begin{tabular}{|l|l|l|p{4cm}|l|}\n\\hline\n")
            sb.append("\\textbf{Deney} & \\textbf{Kategori} & \\textbf{Ciddiyet} & \\textbf{Açıklama} & \\textbf{Zaman} \\\\\n\\hline\n")
            tumSapmalar.forEach { (sapma, expAd) ->
                sb.append("${escapeLatex(expAd)} & ${escapeLatex(sapma.kategori)} & ${escapeLatex(sapma.ciddiyet)} & ${processContent(sapma.aciklama)} & ${escapeLatex(sapma.zaman)} \\\\\n\\hline\n")
            }
            sb.append("\\end{tabular}\n")
            sb.append("\\caption{Deney Sürecinde Kaydedilen Protokol Sapmaları}\n")
            sb.append("\\end{table}\n\n")
        }

        sb.append("\\section{Bulgular}\n")
        sb.append("% Deneysel bulgular ve analiz sonuçları buraya eklenecektir.\n\n")

        sb.append("\\section{Tartışma}\n")
        sb.append("% Bulguların yorumlanması ve literatür karşılaştırması buraya eklenecektir.\n\n")

        sb.append("\\bibliographystyle{apalike}\n")
        sb.append("\\bibliography{references}\n\n")
        sb.append("\\end{document}\n")

        return sb.toString()
    }

    /**
     * Processes content: escapes LaTeX special chars and parses citations.
     */
    private fun processContent(text: String): String {
        // First escape special characters, but we need to be careful with things we want to keep.
        // For simplicity, we escape everything first.
        val escaped = escapeLatex(text)
        // Then we parse citations on the escaped text. 
        // Note: [ and ] are not escaped by our escapeLatex for now, but @ and _ might be.
        return parseCitations(escaped)
    }

    /**
     * Escapes LaTeX special characters.
     */
    private fun escapeLatex(text: String): String {
        return text.replace("\\", "\\textbackslash{}")
            .replace("{", "\\{")
            .replace("}", "\\}")
            .replace("$", "\\$")
            .replace("&", "\\&")
            .replace("#", "\\#")
            .replace("_", "\\_")
            .replace("%", "\\%")
            .replace("^", "\\textasciicircum{}")
            .replace("~", "\\textasciitilde{}")
    }

    /**
     * Regex parser for citations.
     * Converts [@Author2023] format to \cite{Author2023}.
     * Since we escaped _ in escapeLatex, the regex should account for that if it's there.
     * But usually citation keys are alphanumeric.
     */
    fun parseCitations(text: String): String {
        // Simple regex to match [@CitationKey]
        // Note: if _ was escaped to \_, we match that too.
        val regex = Regex("\\[@([\\w\\d\\\\_]+)\\]")
        return text.replace(regex) { matchResult ->
            val key = matchResult.groupValues[1].replace("\\_", "_")
            "\\cite{$key}"
        }
    }

    /**
     * Generates LaTeX, encrypts it and saves it.
     * Integrates with DocumentManager for ByteArray generation.
     */
    suspend fun exportAndSave(
        project: Project,
        key: ByteArray,
        context: Context,
        documentManager: DocumentManager
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val latexContent = generateLatex(project)
            
            // Use DocumentManager to get ByteArray (treating as txt for generic byte conversion)
            val bytes = documentManager.saveDocumentToBytes(latexContent, "txt") 
                ?: latexContent.toByteArray(Charsets.UTF_8)

            // Encryption using AES-256-GCM (EncryptionManager)
            val encryptedBase64 = EncryptionManager.encrypt(bytes, key)

            // Save the encrypted file
            val exportFile = File(context.filesDir, "${project.ad}_export.tex.enc")
            exportFile.writeText(encryptedBase64)
            
            true
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            false
        }
    }
}

package com.labmate.app.data

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class FileTemplate(
    val id: String,
    val name: String,
    val extension: String,
    val description: String,
    val content: String,
    val isSystem: Boolean = true
)

object TemplateRepository {
    val templates = listOf(
        FileTemplate(
            id = "tpl_exp_result",
            name = "Deney Sonuç Şablonu (Sayısal)",
            extension = "csv",
            description = "MALI analizi için optimize edilmiş, standart sütun yapısı.",
            content = "Date,SampleID,Group,Value,Unit,Note\n"
        ),
        FileTemplate(
            id = "tpl_lit_review",
            name = "Literatür Notu Şablonu",
            extension = "md",
            description = "Akademik okumalar için yapılandırılmış özet formatı.",
            content = "# [Başlık]\n**Yazar:** \n**Yıl:** \n\n## Özet\n\n## Temel Bulgular\n\n## Eleştiri & Notlar\n"
        ),
        FileTemplate(
            id = "tpl_lab_inventory",
            name = "Laboratuvar Envanter Listesi",
            extension = "xlsx",
            description = "Malzeme takibi için standart tablo yapısı.",
            content = "Malzeme Adı\tMiktar\tBirim\tSaklama Koşulu\tSon Kullanma Tarihi\n"
        )
    )

    fun getPopulatedContent(template: FileTemplate, projectName: String, researcher: String): String {
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
        val header = when (template.extension) {
            "csv" -> "Project: $projectName, Researcher: $researcher, Created: $timestamp\n"
            "md" -> "---\nProject: $projectName\nResearcher: $researcher\nCreated: $timestamp\n---\n\n"
            else -> "Project: $projectName\tResearcher: $researcher\tCreated: $timestamp\n"
        }
        return header + template.content
    }
}

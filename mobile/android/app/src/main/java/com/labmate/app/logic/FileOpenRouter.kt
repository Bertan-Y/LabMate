package com.labmate.app.logic

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

enum class OpenTarget {
    LATEX_EDITOR, TEXT_EDITOR, SPREADSHEET, RICH_TEXT, IMAGE, PDF, OFFICE, EXTERNAL
}

object FileOpenRouter {

    private val TEXT_EXT = setOf(
        "md", "txt", "csv", "tsv", "json", "xml", "dat", "log", "bib",
        "py", "yml", "yaml", "rst", "ini", "cfg", "plate", "petri"
    )
    private val SHEET_EXT = setOf("xls", "xlsx", "ods")
    private val DOC_EXT = setOf("doc", "docx", "odt")
    private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "gif", "bmp", "webp", "tif", "tiff")
    private val OFFICE_EXT = setOf("ppt", "pptx", "odp", "pps", "ppsx")

    fun targetFor(fileName: String): OpenTarget = when (extensionOf(fileName)) {
        "tex" -> OpenTarget.LATEX_EDITOR
        in TEXT_EXT -> OpenTarget.TEXT_EDITOR
        in SHEET_EXT -> OpenTarget.SPREADSHEET
        in DOC_EXT -> OpenTarget.RICH_TEXT
        in IMAGE_EXT -> OpenTarget.IMAGE
        "pdf" -> OpenTarget.PDF
        in OFFICE_EXT -> OpenTarget.OFFICE
        else -> OpenTarget.EXTERNAL
    }

    fun mimeTypeFor(fileName: String): String = when (extensionOf(fileName)) {
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "webp" -> "image/webp"
        "tif", "tiff" -> "image/tiff"
        "txt", "log", "ini", "cfg", "rst", "py", "bib", "dat" -> "text/plain"
        "md" -> "text/markdown"
        "csv" -> "text/csv"
        "tsv" -> "text/tab-separated-values"
        "json", "plate", "petri" -> "application/json"
        "xml" -> "text/xml"
        "yml", "yaml" -> "text/yaml"
        "tex" -> "application/x-tex"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "ppt", "pps", "ppsx" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        else -> "*/*"
    }

    fun openExternal(context: Context, file: File, mimeType: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(view, "Dosyayı Aç")
            if (context !is Activity) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    private fun extensionOf(fileName: String): String {
        val name = fileName.substringAfterLast('/').substringAfterLast('\\')
        val dot = name.lastIndexOf('.')
        if (dot < 0) return ""
        return name.substring(dot + 1).lowercase()
    }
}

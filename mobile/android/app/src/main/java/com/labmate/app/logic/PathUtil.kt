package com.labmate.app.logic

import java.io.File

object PathUtil {

    private val NAME_UNSAFE = Regex("""[/\\\u0000\r\n\t]|\.\.""")

    fun isUsableLocalPath(path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        if (path.length >= 2 && path[1] == ':' && path[0].isLetter()) return false
        if (path.contains('\\')) return false
        if (!path.startsWith("/")) return false
        // "../" segmentleri kökü aşarak sistem dosyalarına açılır ("/../etc/passwd")
        if (path.split('/').any { it == ".." }) return false
        return try {
            File(path).isFile
        } catch (e: Exception) {
            false
        }
    }

    fun localCacheTarget(path: String?, name: String?, uploadsDir: File): File {
        if (path != null && isUsableLocalPath(path)) return File(path)
        uploadsDir.mkdirs()
        var base = ""
        if (!path.isNullOrEmpty()) base = posixBasename(path.replace('\\', '/'))
        if (base.isEmpty() || base == "." || base == ".." || base.contains(':')) {
            base = sanitizeName(name ?: "dosya")
        }
        base = sanitizeName(base)
        return File(uploadsDir, base)
    }

    fun sanitizeName(raw: String?): String {
        if (raw.isNullOrEmpty()) return "isimsiz"
        var name = NAME_UNSAFE.replace(raw, "_")
        name = name.trim('.', ' ', '\t')
        if (name.codePointCount(0, name.length) > 240) {
            name = name.substring(0, name.offsetByCodePoints(0, 240))
        }
        return name.ifEmpty { "isimsiz" }
    }

    private fun posixBasename(path: String): String {
        val idx = path.lastIndexOf('/')
        return if (idx < 0) path else path.substring(idx + 1)
    }
}

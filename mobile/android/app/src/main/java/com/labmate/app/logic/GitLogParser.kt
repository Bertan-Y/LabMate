package com.labmate.app.logic

/** Masaüstü `git_manager.py:84` pretty formatından ayrıştırılmış commit kaydı. */
data class GitCommit(
    val hash: String,
    val date: String,
    val author: String,
    val message: String
)

enum class DiffLineKind {
    FILE,
    HUNK,
    ADDED,
    REMOVED,
    CONTEXT
}

data class DiffLine(
    val kind: DiffLineKind,
    val text: String
)

/**
 * `git log` / `git diff` çıktısının saf ayrıştırıcısı.
 *
 * Yalnızca metin üzerine çalışır; hiçbir yerde süreç (process) başlatmaz,
 * bu nedenle doğrudan unit test edilebilir.
 */
object GitLogParser {

    /** Masaüstü `git_manager.py:84` ile birebir aynı `--pretty` değeri. */
    const val LOG_PRETTY = "pretty=format:%h|%ci|%an|%s"
    const val MAX_LOG_LINES = 200
    const val MAX_DIFF_LINES = 4_000

    private val SAFE_HASH = Regex("^[0-9a-fA-F]{4,40}$")

    fun isSafeHash(hash: String): Boolean = SAFE_HASH.matches(hash)

    /**
     * `git log --pretty=format:%h|%ci|%an|%s` çıktısını satır satır ayrıştırır.
     * Mesaj `|` içerebilir; bu yüzden `limit = 4` kullanılır (masaüstündeki
     * `line.split("|", 3)` ile aynı davranış).
     */
    fun parseLog(stdout: String): List<GitCommit> {
        if (stdout.isBlank()) return emptyList()
        return stdout.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split("|", limit = 4)
                if (parts.size != 4) return@mapNotNull null
                val hash = parts[0].trim()
                if (!isSafeHash(hash)) return@mapNotNull null
                GitCommit(
                    hash = hash,
                    date = parts[1].trim().take(19),
                    author = parts[2].trim().ifEmpty { "Bilinmeyen" },
                    message = parts[3].trim()
                )
            }
            .take(MAX_LOG_LINES)
            .toList()
    }

    /**
     * Unified diff'i renklendirme sınıfına çevirir.
     * Sıra ve sınıflar masaüstü `git_manager.py:343 _render_diff` ile aynıdır
     * (`---`/`+++` ve `@@`, `-`/`+` kontrollerinden önce gelmelidir).
     */
    fun diffLines(unifiedDiff: String): List<DiffLine> {
        if (unifiedDiff.isEmpty()) return emptyList()
        return unifiedDiff.lineSequence()
            .take(MAX_DIFF_LINES)
            .map { line ->
                val kind = when {
                    line.startsWith("---") || line.startsWith("+++") -> DiffLineKind.FILE
                    line.startsWith("@@") -> DiffLineKind.HUNK
                    line.startsWith("+") -> DiffLineKind.ADDED
                    line.startsWith("-") -> DiffLineKind.REMOVED
                    else -> DiffLineKind.CONTEXT
                }
                DiffLine(kind, line)
            }
            .toList()
    }

    /** Dosyanın commit anındaki içeriğini numaralı satırlara böler (masaüstü `_render_full_content`). */
    fun numberedLines(content: String, maxLines: Int = MAX_DIFF_LINES): List<Pair<Int, String>> {
        if (content.isEmpty()) return emptyList()
        return content.lineSequence()
            .take(maxLines)
            .mapIndexed { index, line -> (index + 1) to line }
            .toList()
    }
}

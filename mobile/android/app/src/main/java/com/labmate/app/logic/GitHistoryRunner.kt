package com.labmate.app.logic

import java.io.File
import java.io.InputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Yerel `git` geçmişini `ProcessBuilder` ile salt okunur okur.
 *
 * Güvenlik kuralları:
 * - Süreç her zaman argüman dizisiyle (`List<String>`) başlatılır;
 *   `Runtime.exec(String)` gibi boşluğa göre ayrıştırma kullanılmaz (shell injection yok).
 * - Repo kökü yalnızca `-C` ile sabitlenir; kullanıcı verisi hiçbir zaman komut seçeneği olmaz.
 * - Dosya yolu canonical doğrulamayla repo içinde yerleştirilir, `--` ayrıacığından sonra
 *   gelir; `-` ile başlayan yollar (seçenek enjeksiyonu) reddedilir.
 * - `git` binary'si yoksa veya çıkış kodu farklıysa sessizce `null` / boş liste döner.
 */
object GitHistoryRunner {

    const val TIMEOUT_MS = 8_000L
    const val MAX_OUTPUT_CHARS = 512 * 1024

    // Masaüstü `git_manager.py:init_repo` ile aynı yapılandırma değerleri.
    const val DESKTOP_COMMIT_AUTHOR = "Bertan Yurteri"
    const val DESKTOP_COMMIT_EMAIL = "bertan@labmate.ai"

    private val readerExecutor = Executors.newCachedThreadPool { task ->
        Thread(task, "labmate-git-reader").apply { isDaemon = true }
    }

    /**
     * Dosyanın Git deposunu bulur — masaüstü `git_manager.py:get_file_history` paritesi.
     *
     * Masaüstünde komut dosyanın dizininde (`os.path.dirname`) çalıştırılır ve git
     * `.git`'i kendisi yukarı doğru arar. Android'de de aynı kural uygulanır:
     * dosyanın dizininden başlanır, `.git` bulunana kadar üst dizinler taranır.
     * Hiçbir üst dizinde `.git` yoksa `null` döner; repo [ensureRepo] ile oluşturulabilir.
     */
    fun repoDirFor(file: File?): File? {
        val target = file?.absoluteFile ?: return null
        var dir = target.parentFile ?: return null
        while (true) {
            if (File(dir, ".git").exists()) return dir
            val parent = dir.parentFile ?: return null
            if (parent.path == dir.path) return null
            dir = parent
        }
    }

    /**
     * Masaüstü `GitManager.init_repo` paritesi: dosyanın dizininde `.git` yoksa
     * sabit argümanlı `git init` + yazar yapılandırması çalıştırır ve dizini döndürür.
     *
     * Güvenlik: komut her zaman `List<String>` ile verilir, `-C` yalnızca çalışma
     * dizinini sabitler; kullanıcı verisi hiçbir zaman komut seçeneği olmaz.
     * `git` binary'si yoksa veya repo oluşturulamazsa `null` döner.
     */
    fun ensureRepo(file: File): File? {
        val dir = file.absoluteFile.parentFile ?: return null
        if (File(dir, ".git").exists()) return dir
        if (!isGitInstalled()) return null
        exec(listOf("git", "-C", dir.absolutePath, "init")) ?: return null
        exec(listOf("git", "-C", dir.absolutePath, "config", "user.name", DESKTOP_COMMIT_AUTHOR))
        exec(listOf("git", "-C", dir.absolutePath, "config", "user.email", DESKTOP_COMMIT_EMAIL))
        return if (File(dir, ".git").exists()) dir else null
    }

    /** `git` binary'si kurulu mu? (Android'de genelde değildir - sessiz false.) */
    fun isGitInstalled(): Boolean = exec(listOf("git", "--version")) != null

    /**
     * Dosyanın repo köküne göre göreli yolunu üretir.
     * Repo dışına taşan yollar `null` ile reddedilir (dizin geçişi koruması).
     */
    fun relativePath(repoDir: File, file: File): String? {
        return try {
            val repoCanonical = repoDir.canonicalFile.path + File.separator
            val fileCanonical = file.canonicalFile.path
            if (!fileCanonical.startsWith(repoCanonical)) return null
            val relative = fileCanonical.substring(repoCanonical.length)
            if (relative.isEmpty()) return null
            if (relative.startsWith("-")) return null
            if (relative.contains(':')) return null
            if (relative.contains('\u0000')) return null
            relative
        } catch (e: Exception) {
            null
        }
    }

    /** `git log --pretty=format:%h|%ci|%an|%s -n <limit> -- <file>` */
    fun history(repoDir: File, relativePath: String): List<GitCommit> {
        val output = exec(
            listOf(
                "git", "-C", repoDir.absolutePath, "log",
                "--pretty=format:${GitLogParser.LOG_PRETTY}",
                "-n", GitLogParser.MAX_LOG_LINES.toString(),
                "--", relativePath
            )
        ) ?: return emptyList()
        return GitLogParser.parseLog(output)
    }

    /** Commit ile çalışma alanı arasındaki unified diff; boşsa `commit^..commit` denenir. */
    fun diff(repoDir: File, relativePath: String, hash: String): String? {
        if (!GitLogParser.isSafeHash(hash)) return null
        val primary = exec(
            listOf("git", "-C", repoDir.absolutePath, "diff", hash, "--", relativePath)
        )
        if (!primary.isNullOrBlank()) return primary
        return exec(
            listOf("git", "-C", repoDir.absolutePath, "diff", "$hash^", hash, "--", relativePath)
        )?.takeIf { it.isNotBlank() }
    }

    /** Commit anındaki tam dosya içeriği (diff alınamadığında yedek görünüm). */
    fun contentAt(repoDir: File, relativePath: String, hash: String): String? {
        if (!GitLogParser.isSafeHash(hash)) return null
        if (relativePath.startsWith("-") || relativePath.contains(':')) return null
        return exec(
            listOf("git", "-C", repoDir.absolutePath, "show", "$hash:$relativePath")
        )
    }

    private fun exec(command: List<String>): String? {
        if (command.isEmpty()) return null
        return try {
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val reader = readerExecutor.submit(Callable { drain(process.inputStream) })
            if (!process.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                reader.cancel(true)
                return null
            }
            val output = try {
                reader.get(2, TimeUnit.SECONDS)
            } catch (e: Exception) {
                null
            }
            if (process.exitValue() != 0) null else output
        } catch (e: Exception) {
            null
        }
    }

    /** Akışı sonuna kadar boşaltır (boru hattı kilitlenmesin) ama yalnızca ilk N karakteri tutar. */
    private fun drain(input: InputStream): String {
        val kept = StringBuilder()
        input.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(8192)
            while (true) {
                val read = reader.read(buffer)
                if (read < 0) break
                if (kept.length < MAX_OUTPUT_CHARS) {
                    val take = minOf(read, MAX_OUTPUT_CHARS - kept.length)
                    kept.append(buffer, 0, take)
                }
            }
        }
        return kept.toString()
    }
}

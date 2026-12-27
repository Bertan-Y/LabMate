package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitHistoryRunnerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `repoDirFor dosyanin dizininde git yoksa ust dizinleri tarar`() {
        val root = tmp.newFolder("projeler", "deneme")
        File(root, ".git").mkdirs()
        val nested = File(root, "veriler").apply { mkdirs() }
        val file = File(nested, "makale.tex").apply { writeText("\\documentclass{article}") }

        assertEquals(root.canonicalFile, GitHistoryRunner.repoDirFor(file)?.canonicalFile)
    }

    @Test
    fun `repoDirFor hicbir ust dizinde git yoksa null donecek`() {
        val dir = tmp.newFolder("git-yok")
        val file = File(dir, "makale.tex").apply { writeText("içerik") }

        assertNull(GitHistoryRunner.repoDirFor(file))
        assertNull(GitHistoryRunner.repoDirFor(null))
    }

    @Test
    fun `relativePath depo disina tasan yollari reddeder`() {
        val repo = tmp.newFolder("repo")
        File(repo, ".git").mkdirs()
        val inside = File(repo, "makale.tex")
        File(repo, "alt").mkdirs()
        val outside = File(tmp.newFolder("baska"), "makale.tex")

        assertEquals("makale.tex", GitHistoryRunner.relativePath(repo, inside))
        assertEquals("alt/makale.tex", GitHistoryRunner.relativePath(repo, File(repo, "alt/makale.tex")))
        assertNull(GitHistoryRunner.relativePath(repo, outside))
    }

    @Test
    fun `ensureRepo mevcut depoyu oldugu gibi dondurur`() {
        val dir = tmp.newFolder("mevcut-repo")
        File(dir, ".git").mkdirs()
        val file = File(dir, "makale.tex").apply { writeText("x") }

        assertEquals(dir.canonicalFile, GitHistoryRunner.ensureRepo(file)?.canonicalFile)
        assertTrue(File(dir, ".git").isDirectory)
    }
}

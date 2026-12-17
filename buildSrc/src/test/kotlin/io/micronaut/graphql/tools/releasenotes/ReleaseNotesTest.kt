package io.micronaut.graphql.tools.releasenotes

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReleaseNotesTest {
    @TempDir
    lateinit var work: File

    private fun fragment(name: String, content: String): File =
        File(work, name).apply { writeText(content) }

    private val history = """
        |Intro.
        |
        |== Unreleased
        |
        |Changes on `2.0.x`.
        |
        |=== What this release changes
        |
        |include::{unreleased-notes}[]
        |
        |== 1.0.0-RC1
        |
        |Released as 1.0.0-RC1.
        |
        |=== What this release changes
        |
        |* Old (#1500): text.
        |""".trimMargin() + "\n"

    @Test
    fun `fragments are sorted by issue number`() {
        val files = listOf(
            fragment("1565.adoc", "* Later (#1565): text.\n"),
            fragment("1550.adoc", "* Earlier (#1550): text.\n"),
            fragment("1559.adoc", "* Middle (#1559): text.\n"),
        )
        assertEquals(listOf(1550, 1559, 1565), ReleaseNotes.fragments(files).map { it.issue })
    }

    @Test
    fun `the bullets of the guide are one line each in issue order`() {
        val fragments = ReleaseNotes.fragments(
            listOf(fragment("20.adoc", "* Second (#20).\n"), fragment("3.adoc", "* First (#3).\n")),
        )
        assertEquals("* First (#3).\n* Second (#20).\n", ReleaseNotes.bullets(fragments))
    }

    @Test
    fun `assembly writes a released section with the bullets where the Unreleased section ends`() {
        val fragments = ReleaseNotes.fragments(
            listOf(fragment("1565.adoc", "* Later (#1565): text.\n"), fragment("1550.adoc", "* Earlier (#1550): text.\n")),
        )
        val expected = """
            |Intro.
            |
            |== Unreleased
            |
            |Changes on `2.0.x`.
            |
            |=== What this release changes
            |
            |include::{unreleased-notes}[]
            |
            |== 9.9.9
            |
            |Released as 9.9.9.
            |
            |=== What this release changes
            |
            |* Earlier (#1550): text.
            |* Later (#1565): text.
            |
            |== 1.0.0-RC1
            |
            |Released as 1.0.0-RC1.
            |
            |=== What this release changes
            |
            |* Old (#1500): text.
            |""".trimMargin() + "\n"
        assertEquals(expected, ReleaseNotes.assemble(history, fragments, "9.9.9"))
    }

    @Test
    fun `release deletes the fragments and writes the section`() {
        val file = File(work, "releaseHistory.adoc").apply { writeText(history) }
        val one = fragment("1550.adoc", "* Only (#1550): text.\n")
        ReleaseNotes.release(file, ReleaseNotes.fragments(listOf(one)), "9.9.9")
        assertFalse(one.exists())
        assertTrue(file.readText().contains("== 9.9.9\n\nReleased as 9.9.9.\n\n=== What this release changes\n\n* Only (#1550): text.\n"))
    }

    @Test
    fun `a failed assembly deletes nothing`() {
        val file = File(work, "releaseHistory.adoc").apply { writeText(history) }
        val one = fragment("1550.adoc", "* Only (#1550): text.\n")
        assertThrows(IllegalArgumentException::class.java) {
            ReleaseNotes.release(file, ReleaseNotes.fragments(listOf(one)), "9.9")
        }
        assertTrue(one.exists())
    }

    @Test
    fun `a fragment that is not exactly one bullet line fails with its name`() {
        val two = fragment("1.adoc", "* One (#1).\n* Two (#1).\n")
        val prose = fragment("2.adoc", "Some prose without a bullet.\n")
        val empty = fragment("3.adoc", "\n")
        for (file in listOf(two, prose, empty)) {
            val error = assertThrows(IllegalArgumentException::class.java) { ReleaseNotes.fragments(listOf(file)) }
            val message = error.message.orEmpty()
            assertTrue(message.contains(file.name) && message.contains("exactly one line"), error.message)
        }
    }

    @Test
    fun `a fragment whose name is not an issue number fails`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            ReleaseNotes.fragments(listOf(fragment("fix-cache.adoc", "* Text (#1).\n")))
        }
        assertTrue(error.message.orEmpty().contains("<issue>.adoc"), error.message)
    }

    @Test
    fun `a release with no fragments and a bullet left in the Unreleased section fail`() {
        assertThrows(IllegalArgumentException::class.java) { ReleaseNotes.assemble(history, emptyList(), "9.9.9") }
        val stray = history.replace("Changes on `2.0.x`.\n", "Changes on `2.0.x`.\n\n* Hand-written (#9).\n")
        val error = assertThrows(IllegalStateException::class.java) {
            ReleaseNotes.assemble(stray, ReleaseNotes.fragments(listOf(fragment("1.adoc", "* A (#1).\n"))), "9.9.9")
        }
        assertTrue(error.message.orEmpty().contains("bullet of its own"), error.message)
    }
}

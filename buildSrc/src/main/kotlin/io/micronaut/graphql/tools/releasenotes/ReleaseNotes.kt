package io.micronaut.graphql.tools.releasenotes

import java.io.File

/** One release-note fragment: the bullet that a change adds to the release notes, named by the issue of the change. */
data class Fragment(val issue: Int, val file: File, val bullet: String)

/**
 * The release-note fragments under `src/main/docs/guide/release-notes/unreleased/` and their assembly into `releaseHistory.adoc` (#1589).
 * The functions are pure except [release], which the release task calls; the tests call the rest directly.
 */
object ReleaseNotes {
    const val UNRELEASED_HEADING = "== Unreleased"
    private val FILE_NAME = Regex("""(\d+)\.adoc""")
    private val VERSION = Regex("""\d+\.\d+\.\d+(-(M|RC)[1-9]\d*)?""")

    /** The fragments of [files], sorted by issue number. A file is a fragment when its name is `<issue>.adoc`. */
    fun fragments(files: Iterable<File>): List<Fragment> {
        val fragments = files.filter { it.name.endsWith(".adoc") }.map { file ->
            val issue = FILE_NAME.matchEntire(file.name)?.groupValues?.get(1)?.toInt()
                ?: throw IllegalArgumentException("Release-note fragment ${file.name} must be named <issue>.adoc, for example 1589.adoc.")
            Fragment(issue, file, bullet(file))
        }.sortedBy { it.issue }
        fragments.groupBy { it.issue }.filterValues { it.size > 1 }.keys.firstOrNull()?.let {
            throw IllegalArgumentException("Two release-note fragments name issue $it.")
        }
        return fragments
    }

    /** The one line of a fragment: a bullet of the release notes, nothing else. */
    fun bullet(file: File): String {
        val lines = file.readLines().filter { it.isNotBlank() }
        if (lines.size != 1 || !lines[0].startsWith("* ")) {
            throw IllegalArgumentException(
                "Release-note fragment ${file.name} must be exactly one line that starts with `* ` (the bullet of the release notes), " +
                    "found ${lines.size} non-blank line(s). Write the bullet on one line and nothing else."
            )
        }
        return lines[0]
    }

    /** The bullets of the fragments, one line each, as the guide includes them between releases. */
    fun bullets(fragments: List<Fragment>): String = fragments.joinToString("") { it.bullet + "\n" }

    /**
     * [history] with a new `== version` section in the place of the Unreleased section's end: the section sits right after the
     * Unreleased section and before the next released one. The Unreleased section keeps its heading, intro and include line.
     */
    fun assemble(history: String, fragments: List<Fragment>, version: String): String {
        require(VERSION.matches(version)) { "The release version `$version` is not X.Y.Z, X.Y.Z-M<n> or X.Y.Z-RC<n>." }
        require(fragments.isNotEmpty()) { "No release-note fragments under release-notes/unreleased: there is nothing to release as $version." }
        val lines = history.split("\n")
        val start = lines.indexOf(UNRELEASED_HEADING)
        require(start >= 0) { "releaseHistory.adoc has no `$UNRELEASED_HEADING` heading." }
        val next = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("== ") } ?: lines.size
        val stray = (start until next).firstOrNull { lines[it].startsWith("* ") }
        check(stray == null) {
            "The Unreleased section of releaseHistory.adoc has a bullet of its own (line ${stray!! + 1}). " +
                "Move it into a fragment under release-notes/unreleased/<issue>.adoc first; the task does not delete it."
        }
        val section = listOf("== $version", "", "Released as $version.", "", "=== What this release changes", "") +
            fragments.map { it.bullet } + ""
        return (lines.subList(0, next) + section + lines.subList(next, lines.size)).joinToString("\n")
    }

    /** Assembles the fragments into [history], then deletes them. Nothing changes when the assembly fails. */
    fun release(history: File, fragments: List<Fragment>, version: String) {
        history.writeText(assemble(history.readText(), fragments, version))
        fragments.forEach { check(it.file.delete()) { "Could not delete the fragment ${it.file.name}." } }
    }
}

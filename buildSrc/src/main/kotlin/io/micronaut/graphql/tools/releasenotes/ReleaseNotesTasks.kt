package io.micronaut.graphql.tools.releasenotes

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.work.DisableCachingByDefault
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Writes the bullets of the fragments into a file that the guide includes between releases (see `releaseHistory.adoc`). */
@CacheableTask
abstract class GenerateUnreleasedNotes : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fragments: ConfigurableFileCollection

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun generate() {
        val text = ReleaseNotes.bullets(ReleaseNotes.fragments(fragments.files))
        output.get().asFile.apply { parentFile.mkdirs() }.writeText(text)
    }
}

/** `-PreleaseVersion=<v>`: assembles the fragments into a new section of `releaseHistory.adoc` and deletes them. Run at release time only. */
@DisableCachingByDefault(because = "rewrites releaseHistory.adoc in the source tree and deletes the fragments")
abstract class AssembleReleaseNotes : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fragments: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val history: RegularFileProperty

    @get:Input
    @get:Optional
    abstract val releaseVersion: Property<String>

    @TaskAction
    fun release() {
        val version = releaseVersion.orNull?.takeIf { it.isNotBlank() }
            ?: throw GradleException("Pass the version of the release: ./gradlew assembleReleaseNotes -PreleaseVersion=<version>")
        ReleaseNotes.release(history.get().asFile, ReleaseNotes.fragments(fragments.files), version)
    }
}

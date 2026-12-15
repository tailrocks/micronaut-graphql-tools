package io.micronaut.graphql.tools.pomcheck

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element
import java.io.StringReader
import java.io.StringWriter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.xml.sax.InputSource

/**
 * Copies a generated POM without the dependencies on this project's own group, for micronaut-build's `PomChecker` (`checkBom`, `checkPom`).
 *
 * The checker downloads the POM of every dependency itself and asks each repository in turn, Maven Central last. For a snapshot it asks
 * for `maven-metadata.xml` first. This project's modules are not on Maven Central, so those requests can only answer 404, and under an
 * HTTP 429 they run through the checker's six retries and fail the task (#1635). The answer never matters: the checker skips a missing
 * dependency of the project's own group, and reads a dependency POM only to follow an imported BOM, which no own module is.
 * Every other dependency stays in the POM and is checked as before. So does the structure check of a BOM (a dependency outside
 * `dependencyManagement`): in a `pom` packaging project only the managed entries are dropped.
 */
@CacheableTask
abstract class OwnArtifactFreePom : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val pom: RegularFileProperty

    /** The group whose dependencies are dropped: the group of the project, which the checker also exempts. */
    @get:Input
    abstract val ownGroup: Property<String>

    @get:OutputFile
    abstract val filteredPom: RegularFileProperty

    @TaskAction
    fun filter() {
        filteredPom.get().asFile.apply { parentFile.mkdirs() }
            .writeText(PomFilter.withoutGroup(pom.get().asFile.readText(), ownGroup.get()))
    }
}

/** The rewrite behind [OwnArtifactFreePom]. The tests call it directly. */
internal object PomFilter {
    fun withoutGroup(pom: String, group: String): String {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val document = factory.newDocumentBuilder().parse(InputSource(StringReader(pom)))
        val bom = document.documentElement.child("packaging")?.textContent?.trim() == "pom"
        val dependencies = document.getElementsByTagNameNS("*", "dependency")
        val own = (0 until dependencies.length).map { dependencies.item(it) as Element }.filter { dependency ->
            val managed = dependency.parentNode.parentNode.let { it is Element && it.localName == "dependencyManagement" }
            (managed || !bom) && dependency.child("groupId")?.textContent?.trim() == group
        }
        own.forEach { it.parentNode.removeChild(it) }
        val out = StringWriter()
        TransformerFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        }.newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        }.transform(DOMSource(document), StreamResult(out))
        return out.toString()
    }
}

private fun Element.child(name: String): Element? =
    (0 until childNodes.length).map { childNodes.item(it) }.firstOrNull { it is Element && it.localName == name } as Element?

package io.micronaut.graphql.tools.nestedbuild

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class NestedBuildPropertiesTest {
    @Test
    fun `cuts the retry lines from the properties and ignores comments`() {
        val properties = """
            org.gradle.parallel=true
            # systemProp.org.gradle.internal.repository.max.tentatives=99
            systemProp.org.gradle.internal.repository.max.tentatives = 6
            systemProp.org.gradle.internal.repository.initial.backoff=4000
            systemProp.org.gradle.internal.http.connectionTimeout=180000
        """.trimIndent()
        assertEquals(
            listOf(
                "systemProp.org.gradle.internal.repository.max.tentatives=6",
                "systemProp.org.gradle.internal.repository.initial.backoff=4000",
            ),
            NestedBuildProperties.downloadRetry(properties),
        )
        assertEquals(
            "systemProp.org.gradle.internal.repository.max.tentatives=6;systemProp.org.gradle.internal.repository.initial.backoff=4000",
            NestedBuildProperties.downloadRetryProperty(properties),
        )
    }

    @Test
    fun `fails when the root properties set no retry policy`() {
        val failure = assertThrows<IllegalStateException> {
            NestedBuildProperties.downloadRetry("# systemProp.org.gradle.internal.repository.max.tentatives=6\norg.gradle.parallel=true")
        }
        assertTrue(failure.message.orEmpty().contains("max.tentatives"))
    }

    @Test
    fun `asks Maven Central before the plugin portal and hands the block over as one property value`() {
        val block = NestedBuildProperties.pluginRepositories
        assertTrue(block.indexOf("mavenCentral()") in 0 until block.indexOf("gradlePluginPortal()"))
        assertEquals(block, NestedBuildProperties.pluginRepositoriesProperty().split(';').joinToString("\n", postfix = "\n"))
    }
}

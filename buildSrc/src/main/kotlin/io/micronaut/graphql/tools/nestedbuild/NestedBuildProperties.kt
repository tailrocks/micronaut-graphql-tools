package io.micronaut.graphql.tools.nestedbuild

/**
 * The `gradle.properties` lines that make a nested build (a sample, a TestKit project, a generated corpus build) wait out a Maven Central
 * HTTP 429 as the root build does. A nested build does not read the `gradle.properties` of the root build, and Gradle's default is three
 * attempts and 3 seconds in all, which does not outlast a rate limit (#1635, #1637).
 *
 * The root `gradle.properties` is the one source: the lines are cut from it, so a change of the retry policy reaches every nested build.
 * The build scripts that start nested builds hand the lines to their tests as a system property.
 */
object NestedBuildProperties {
    private val retryKeys = listOf(
        "systemProp.org.gradle.internal.repository.max.tentatives",
        "systemProp.org.gradle.internal.repository.initial.backoff",
    )

    /**
     * The `pluginManagement` block of a generated nested build (the dependency seed, the Kotlin corpus builds, the TestKit builds of the Gradle
     * plugin). Gradle asks the plugin repositories in order and does not go on to the next one when a repository fails (a refused connection,
     * HTTP 429 or 5xx): only an answer "not found" does. A plugin portal that fails therefore hides what Maven Central holds, so Central comes
     * first and the portal answers for the plugins that Central lacks (#1657).
     */
    private val pluginRepositoryLines = listOf(
        "pluginManagement {",
        "    repositories {",
        "        mavenCentral()",
        "        gradlePluginPortal()",
        "    }",
        "}",
    )

    val pluginRepositories: String = pluginRepositoryLines.joinToString("\n", postfix = "\n")

    /** [pluginRepositories] as one system property value: the lines joined by `;` (none contains one), which a test reads back with `split(';')`. */
    fun pluginRepositoriesProperty(): String = pluginRepositoryLines.joinToString(";")

    /** The download retry lines of [rootGradleProperties], each as `key=value`; fails when the root build does not set one. */
    fun downloadRetry(rootGradleProperties: String): List<String> {
        val lines = rootGradleProperties.lineSequence().map { it.trim() }.filter { !it.startsWith("#") }.toList()
        return retryKeys.map { key ->
            lines.lastOrNull { it.substringBefore('=').trim() == key }?.let { "$key=${it.substringAfter('=').trim()}" }
                ?: throw IllegalStateException("The root gradle.properties does not set $key, which every nested build repeats")
        }
    }

    /** [downloadRetry] as one system property value: the lines joined by `;` (a value of the lines contains none). */
    fun downloadRetryProperty(rootGradleProperties: String): String = downloadRetry(rootGradleProperties).joinToString(";")
}

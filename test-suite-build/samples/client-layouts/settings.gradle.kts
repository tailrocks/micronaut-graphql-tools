// The consumer's settings, as in the gradle-plugin-client sample: the repository that holds the plugin and the library under test.
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven(url = providers.gradleProperty("graphqlToolsRepository").get()) }
            filter { includeGroup("io.micronaut.graphql.tools") }
        }
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("io.micronaut.graphql.tools") version providers.gradleProperty("graphqlToolsVersion").get()
    }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven(url = providers.gradleProperty("graphqlToolsRepository").get()) }
            filter { includeGroup("io.micronaut.graphql.tools") }
        }
        mavenCentral()
    }
}

buildCache {
    local {
        providers.gradleProperty("sampleBuildCache").orNull?.let { directory = file(it) }
    }
}

rootProject.name = "client-layouts"

// The two layouts of the guide: client-a and client-b generate from one canonical schema and set of operations; units and styles each
// hold several generation units in one module.
include("client-a", "client-b", "units", "styles", "scalars", "packages", "probe")

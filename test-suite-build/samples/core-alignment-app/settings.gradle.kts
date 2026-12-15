// An application on the Micronaut platform that the library does not require (#1630): the platform manages an older core than the one
// the library asks for. The library comes from the repository of the build, the rest from Maven Central. The test passes the values as
// Gradle properties.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("io.micronaut.application") version providers.gradleProperty("micronautGradlePluginVersion").get()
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

rootProject.name = "core-alignment-app"

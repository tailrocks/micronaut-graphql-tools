// What a consumer's settings file needs on top of a Micronaut library project: the plugin versions, and the repository that
// holds the library under test. The test passes the values as Gradle properties.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("io.micronaut.library") version providers.gradleProperty("micronautGradlePluginVersion").get()
        id("org.jetbrains.kotlin.jvm") version providers.gradleProperty("kotlinVersion").get()
        id("org.jetbrains.kotlin.kapt") version providers.gradleProperty("kotlinVersion").get()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        exclusiveContent {
            forRepository { maven(url = providers.gradleProperty("graphqlToolsRepository").get()) }
            filter { includeGroup("io.micronaut.graphql.tools") }
        }
    }
}

buildCache {
    local {
        providers.gradleProperty("sampleBuildCache").orNull?.let { directory = file(it) }
    }
}

rootProject.name = "kotlin-kapt"

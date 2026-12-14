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

rootProject.name = "gradle-dsl"

// The same build file in the two DSLs of Gradle: every line of the guide's DSL page is in one of them.
include("kotlin", "groovy")

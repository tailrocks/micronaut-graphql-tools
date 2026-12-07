// The consumer's settings, as in the gradle-plugin-client sample: the repository that holds the plugin and the library under test.
pluginManagement {
    repositories {
        maven(url = providers.gradleProperty("graphqlToolsRepository").get())
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("io.micronaut.graphql.tools") version providers.gradleProperty("graphqlToolsVersion").get()
    }
}

dependencyResolutionManagement {
    repositories {
        maven(url = providers.gradleProperty("graphqlToolsRepository").get())
        mavenCentral()
    }
}

rootProject.name = "gradle-dsl"

// The same build file in the two DSLs of Gradle: every line of the guide's DSL page is in one of them.
include("kotlin", "groovy")

pluginManagement {
    repositories {
        maven(url = providers.gradleProperty("graphqlToolsRepository").get())
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("io.micronaut.library") version providers.gradleProperty("micronautGradlePluginVersion").get()
        id("io.micronaut.graphql.tools") version providers.gradleProperty("graphqlToolsVersion").get()
        id("org.jetbrains.kotlin.jvm") version providers.gradleProperty("kotlinVersion").get()
        id("com.apollographql.apollo") version providers.gradleProperty("apolloKotlinVersion").get()
    }
}

dependencyResolutionManagement {
    repositories {
        maven(url = providers.gradleProperty("graphqlToolsRepository").get())
        mavenCentral()
    }
}

buildCache {
    local {
        providers.gradleProperty("sampleBuildCache").orNull?.let { directory = file(it) }
    }
}

rootProject.name = "schema-export-gradle"
include("application", "client")

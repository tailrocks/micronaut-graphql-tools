// The consumer's settings, as in the gradle-plugin-client sample: the repository that holds the plugins and the library under test.
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven(url = providers.gradleProperty("graphqlToolsRepository").get()) }
            // the marker of the plugin id io.micronaut.graphql.tools.client has the group of its id, a subgroup of the library's
            filter { includeGroupAndSubgroups("io.micronaut.graphql.tools") }
        }
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("io.micronaut.graphql.tools.client") version providers.gradleProperty("graphqlToolsVersion").get()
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

rootProject.name = "client-convention"

// client generates a client and nothing else; app is an application that depends on it.
include("client", "app")

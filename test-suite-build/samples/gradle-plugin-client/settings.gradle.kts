// What a consumer's settings file needs: the repository that holds the plugin marker and the library under test (the repository of
// the build, never a local Maven repository), and Maven Central for the rest. The test passes the values as Gradle properties.
// tag::settings[]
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
// end::settings[]

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven(url = providers.gradleProperty("graphqlToolsRepository").get()) }
            filter { includeGroup("io.micronaut.graphql.tools") }
        }
        providers.gradleProperty("extraRepository").orNull?.let { maven(url = it) }
        mavenCentral()
    }
}

buildCache {
    local {
        providers.gradleProperty("sampleBuildCache").orNull?.let { directory = file(it) }
    }
}

rootProject.name = "gradle-plugin-client"

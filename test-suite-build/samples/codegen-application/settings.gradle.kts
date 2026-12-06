// The sample as a user of a published version builds it: the plugin and the library come from a repository. The test points the
// repository at the repository of this build and removes the credentials, which a local directory does not need.
// tag::repository[]
pluginManagement {
    repositories {
        maven {
            url = uri("https://maven.pkg.github.com/tailrocks/micronaut-graphql-tools")
            // tag::credentials[]
            credentials {
                username = providers.gradleProperty("gpr.user").orNull ?: System.getenv("GITHUB_ACTOR")
                password = providers.gradleProperty("gpr.key").orNull ?: System.getenv("GITHUB_TOKEN")
            }
            // end::credentials[]
        }
        mavenCentral()
    }
    plugins {
        id("io.micronaut.graphql.tools") version "1.0.0-SNAPSHOT"
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven {
            url = uri("https://maven.pkg.github.com/tailrocks/micronaut-graphql-tools")
            // tag::library-credentials[]
            credentials {
                username = providers.gradleProperty("gpr.user").orNull ?: System.getenv("GITHUB_ACTOR")
                password = providers.gradleProperty("gpr.key").orNull ?: System.getenv("GITHUB_TOKEN")
            }
            // end::library-credentials[]
            content { includeGroup("io.micronaut.graphql.tools") }
        }
    }
}
// end::repository[]

buildCache {
    local {
        providers.gradleProperty("sampleBuildCache").orNull?.let { directory = file(it) }
    }
}

rootProject.name = "codegen-application"

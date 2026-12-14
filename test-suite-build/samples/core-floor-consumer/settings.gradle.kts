// An application on an older Micronaut core line that adds the GraphQL client. The library comes from the repository of the build, the rest from
// Maven Central. The test passes the values as Gradle properties.
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven(url = providers.gradleProperty("graphqlToolsRepository").get()) }
            filter { includeGroup("io.micronaut.graphql.tools") }
        }
        mavenCentral()
    }
}

rootProject.name = "core-floor-consumer"

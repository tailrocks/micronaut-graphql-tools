// tag::settings[]
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = providers.gradleProperty('graphqlToolsRepository').get() } }
            filter { includeGroup 'io.micronaut.graphql.tools' }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}
// end::settings[]

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = providers.gradleProperty('graphqlToolsRepository').get() } }
            filter { includeGroup 'io.micronaut.graphql.tools' }
        }
        mavenCentral()
    }
}

rootProject.name = 'gradle-catalog'

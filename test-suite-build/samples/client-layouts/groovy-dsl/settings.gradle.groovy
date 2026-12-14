pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = providers.gradleProperty('graphqlToolsRepository').get() } }
            filter { includeGroup 'io.micronaut.graphql.tools' }
        }
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id 'io.micronaut.graphql.tools' version providers.gradleProperty('graphqlToolsVersion').get()
    }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = providers.gradleProperty('graphqlToolsRepository').get() } }
            filter { includeGroup 'io.micronaut.graphql.tools' }
        }
        mavenCentral()
    }
}

rootProject.name = 'client-layouts'

include 'client-a', 'client-b', 'units', 'styles', 'scalars', 'packages'

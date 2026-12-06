pluginManagement {
    repositories {
        maven { url = providers.gradleProperty('graphqlToolsRepository').get() }
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id 'io.micronaut.graphql.tools' version providers.gradleProperty('graphqlToolsVersion').get()
    }
}

dependencyResolutionManagement {
    repositories {
        maven { url = providers.gradleProperty('graphqlToolsRepository').get() }
        mavenCentral()
    }
}

rootProject.name = 'gradle-plugin-client'

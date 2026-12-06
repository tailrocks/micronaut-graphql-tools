// tag::settings[]
pluginManagement {
    repositories {
        maven { url = providers.gradleProperty('graphqlToolsRepository').get() }
        gradlePluginPortal()
        mavenCentral()
    }
}
// end::settings[]

dependencyResolutionManagement {
    repositories {
        maven { url = providers.gradleProperty('graphqlToolsRepository').get() }
        mavenCentral()
    }
}

rootProject.name = 'gradle-catalog'

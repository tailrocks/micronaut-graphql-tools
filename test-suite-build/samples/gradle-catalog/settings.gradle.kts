// The version of the plugin is in gradle/libs.versions.toml: pluginManagement only says where the plugin comes from. The repository
// of the build under test replaces the repository of a release, which the distribution page shows.
// tag::settings[]
pluginManagement {
    repositories {
        maven(url = providers.gradleProperty("graphqlToolsRepository").get())
        gradlePluginPortal()
        mavenCentral()
    }
}
// end::settings[]

dependencyResolutionManagement {
    repositories {
        maven(url = providers.gradleProperty("graphqlToolsRepository").get())
        mavenCentral()
    }
}

rootProject.name = "gradle-catalog"

// tag::settings[]
pluginManagement {
    repositories {
        mavenLocal()
        mavenCentral()
    }
    plugins {
        id 'io.micronaut.graphql.tools' version '2.0.0-SNAPSHOT'
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal()
        mavenCentral()
    }
}
// end::settings[]

rootProject.name = 'codegen-application'

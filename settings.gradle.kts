pluginManagement {
    // Maven Central first: Gradle asks the repositories in order and does not go on to the next one when a repository fails (HTTP 429/5xx,
    // a dropped connection), only when it answers "not found". The io.micronaut.build plugins and their libraries are on Central; the
    // portal answers for what Central lacks (#1657).
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("io.micronaut.build.shared.settings") version "8.2.9"
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "graphql-tools-parent"

include("graphql-tools")
include("graphql-tools-binding")
include("graphql-tools-bom")
include("graphql-tools-scalars")
include("graphql-tools-micrometer")
include("graphql-tools-opentelemetry")
include("graphql-tools-upload")
include("graphql-tools-security")
include("graphql-tools-testing")
include("graphql-tools-client")
include("graphql-tools-client-testing")
include("graphql-tools-codegen")
include("graphql-tools-maven-plugin")
include("graphql-tools-gradle-plugin")
include("graphql-tools-processor")
include("test-suite-benchmarks")
include("test-suite-benchmarks-client")
include("test-suite-tck")
include("test-suite-java")
include("test-suite-serde")
include("test-suite-codegen-java")
include("test-suite-codegen-groovy")
include("test-suite-codegen-java-bean")
include("test-suite-codegen-kotlin")
include("test-suite-codegen-manifests")
include("test-suite-kotlin")
include("test-suite-groovy")
include("test-suite-build")
include("docs-examples-java")
include("docs-examples-kotlin")
include("docs-examples-groovy")

configure<io.micronaut.build.MicronautBuildSettingsExtension> {
    useStandardizedProjectNames = true
    importMicronautCatalog()
    importMicronautCatalog("micronaut-graphql")
    importMicronautCatalog("micronaut-micrometer")
    importMicronautCatalog("micronaut-tracing")
    importMicronautCatalog("micronaut-security")
    importMicronautCatalog("micronaut-serde")
    importMicronautCatalog("micronaut-validation")
    importMicronautCatalog("micronaut-rxjava2")
    importMicronautCatalog("micronaut-rxjava3")
    importMicronautCatalog("micronaut-kotlin")
    importMicronautCatalog("micronaut-logging")
}

// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.RootContracts
// end::imports[]

plugins {
    java
    id("io.micronaut.graphql.tools")
}

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

val micronautPlatform = providers.gradleProperty("micronautPlatformVersion").get()

// The generated model carries Micronaut annotations, so the annotations are on the compile class path. The Micronaut annotation processor
// is off by default: it is not part of the plugin, and what it makes an edit cost belongs to it. -PmicronautProcessor=true puts it on the
// processor path, which is what a Micronaut application has.
dependencies {
    implementation(platform("io.micronaut.platform:micronaut-platform:$micronautPlatform"))
    implementation("io.micronaut:micronaut-inject")
    if (providers.gradleProperty("micronautProcessor").orNull == "true") {
        annotationProcessor(platform("io.micronaut.platform:micronaut-platform:$micronautPlatform"))
        annotationProcessor("io.micronaut:micronaut-inject-java")
    }
}

// What the Micronaut Gradle plugin sets for a Micronaut application: incremental processing of the annotated packages.
if (providers.gradleProperty("micronautProcessor").orNull == "true") {
    tasks.withType<JavaCompile>().configureEach {
        options.compilerArgs.addAll(listOf("-Amicronaut.processing.incremental=true", "-Amicronaut.processing.annotations=example.*"))
    }
}

// tag::generation[]
graphqlTools {
    addRuntimeDependency = false
    codegen {
        packageName = "example"
        rootContracts = RootContracts.NONE
    }
}
// end::generation[]

// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
import io.micronaut.graphql.tools.gradle.options.client.ClientStyle
// end::imports[]

plugins {
    java
    id("io.micronaut.graphql.tools")
}

val graphqlToolsVersion = providers.gradleProperty("graphqlToolsVersion").get()

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

// tag::consumer[]
// The plugin, the generator, the processor and the client library all come from one version: the BOM manages the two
// that the build declares, and the plugin adds the generator and the client library at its own version.
dependencies {
    val micronautPlatform = platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty("micronautPlatformVersion").get()}")
    val graphqlToolsBom = platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:$graphqlToolsVersion")
    implementation(micronautPlatform)
    implementation(graphqlToolsBom)
    annotationProcessor(micronautPlatform)
    annotationProcessor(graphqlToolsBom)
    implementation("io.micronaut.graphql.tools:micronaut-graphql-tools")
    annotationProcessor("io.micronaut.graphql.tools:micronaut-graphql-tools-processor")
    annotationProcessor("io.micronaut:micronaut-inject-java")
    // tag::client-dependencies[]
    annotationProcessor("io.micronaut.serde:micronaut-serde-processor")
    implementation("io.micronaut.serde:micronaut-serde-jackson")
    // end::client-dependencies[]
}

// tag::client-spec[]
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = "example.catalog"
        schemaDirs.from("src/main/graphql/catalog")
    }
}
// end::client-spec[]

// tag::client-styles[]
// A second client of the same schema in the legacy style: its own package, its own output directory.
graphqlTools {
    codegen("legacy") {
        mode = Mode.CLIENT
        client {
            style = ClientStyle.APOLLO_LEGACY
        }
        packageName = "example.legacy"
        schemaDirs.from("src/main/graphql/catalog")
        publishTypeMappings = false   // the same schema maps types to different classes in each package
    }
}
// end::client-styles[]
// end::consumer[]

// Prints the version of every GraphQL tools artifact that the build resolves, for the test to read.
tasks.register("toolsVersions") {
    val configurations = listOf("graphqlToolsCodegenClasspath", "compileClasspath", "annotationProcessor")
        .map { project.configurations.getByName(it) }
    doLast {
        configurations.forEach { configuration ->
            configuration.incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion }
                .filter { it.group == "io.micronaut.graphql.tools" }
                .forEach { println("TOOLS ${configuration.name} ${it.name} ${it.version}") }
        }
    }
}

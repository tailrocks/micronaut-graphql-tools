plugins {
    java
}

val graphqlToolsVersion = providers.gradleProperty("graphqlToolsVersion").get()
val micronautCore = providers.gradleProperty("consumerMicronautCore").get()

// The application's own Micronaut core: its BOM, and a core module that the client does not use. The client must not lift either.
dependencies {
    implementation(platform("io.micronaut:micronaut-core-bom:$micronautCore"))
    implementation("io.micronaut:micronaut-http-client-jdk")
    implementation("io.micronaut.graphql.tools:micronaut-graphql-tools-client:$graphqlToolsVersion")
}

// Prints every component of the runtime class path as `RESOLVED group:name:version`.
val resolvedVersions by tasks.registering {
    val components = configurations.named("runtimeClasspath").map { configuration ->
        configuration.incoming.resolutionResult.allComponents.mapNotNull { component ->
            component.moduleVersion?.let { "${it.group}:${it.name}:${it.version}" }
        }
    }
    inputs.property("components", components)
    doLast {
        components.get().sorted().forEach { println("RESOLVED $it") }
    }
}

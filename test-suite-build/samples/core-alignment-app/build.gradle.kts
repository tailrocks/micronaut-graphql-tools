plugins {
    id("io.micronaut.application")
}

val graphqlToolsVersion = providers.gradleProperty("graphqlToolsVersion").get()

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

application {
    mainClass.set("example.Application")
}

// The platform of the application manages core 5.2.x, which is older than the core that the library requires.
micronaut {
    version.set(providers.gradleProperty("micronautPlatformVersion"))
    runtime("netty")
    processing {
        incremental(true)
        annotations("example.*")
    }
}

dependencies {
    implementation(platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:$graphqlToolsVersion"))
    implementation("io.micronaut.graphql.tools:micronaut-graphql-tools")
    implementation("io.micronaut.serde:micronaut-serde-jackson")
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

// Starts the application on a free port and answers a GET route, the GraphQL endpoint with GET and POST.
val startAndGet by tasks.registering(JavaExec::class) {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("example.Check")
}

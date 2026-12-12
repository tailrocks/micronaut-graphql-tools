import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

plugins {
    id("io.micronaut.build.internal.graphql-tools-module")
}

// The GraphQL client (#683, #684): a runtime library for applications that call a GraphQL server. It is pure Java and compiles with
// --release 17. The API names no graphql-java, graphql-tools, Jackson or Reactor type; the HTTP client and the Serde API are
// its api dependencies, and the WebSocket and retry modules are compile-only, so an application adds them to use those parts.
dependencies {
    api(mn.micronaut.http.client.core)
    api(mnSerde.micronaut.serde.api)
    // the nullable annotation that the generated client models use by default (#671): an annotation-only jar with no dependencies
    api(mn.jspecify)
    compileOnly(mn.micronaut.websocket)
    compileOnly(mn.micronaut.retry)

    testImplementation(mnTest.micronaut.test.spock)
    testImplementation(mn.micronaut.inject.groovy)
    testImplementation(mn.micronaut.inject.java)
    testImplementation(mn.micronaut.http.client)
    // the JDK HTTP transport: the upload specs send through it, because it finds the multipart writer that the standalone client lacks
    testImplementation(mn.micronaut.http.client.jdk)
    testImplementation(mn.micronaut.http.server.netty)
    testImplementation(mn.micronaut.websocket)
    testImplementation(mn.reactor)
    testImplementation(libs.micronaut.reactor)
    testImplementation(mn.micronaut.retry)
    testImplementation(libs.jetbrains.annotations)
    // The codec specs run on Micronaut Serialization with its JSON implementation, and no Jackson databind is on the test classpath.
    testImplementation(mnSerde.micronaut.serde.jackson)
    // Models.java: polymorphic results use the Jackson annotations that Micronaut Serialization reads; annotations only, no databind
    testImplementation(mn.jackson.annotations)
    testAnnotationProcessor(mn.micronaut.inject.java)
    testAnnotationProcessor(mnSerde.micronaut.serde.processor)
    testRuntimeOnly(mnLogging.logback.classic)
}

// The client's own version is what the startup compares with the version that the generator stamped on the generated code
// (GeneratorVersionGuard): a build-time resource, so that the two cannot drift apart.
val clientVersionDir = layout.buildDirectory.dir("generated/resources/client-version")
val generateClientVersion = tasks.register("generateClientVersion") {
    description = "Writes the version of this build to a resource that the client reads."
    val version = project.version.toString()
    val output = clientVersionDir.map { it.file("META-INF/micronaut-graphql-tools/client.properties") }
    inputs.property("version", version)
    outputs.file(output)
    doLast {
        output.get().asFile.apply {
            parentFile.mkdirs()
            writeText("version=$version\n")
        }
    }
}
sourceSets.main {
    resources.srcDir(clientVersionDir)
}
tasks.processResources {
    dependsOn(generateClientVersion)
}
tasks.withType<Jar>().configureEach {
    dependsOn(generateClientVersion)
}

// The client runs in an application that calls a server, so it must not bring the server stack: no graphql-java and no
// graphql-tools runtime on either main classpath. The check reads the resolved components by their identifier, not by a display
// name: a project is `project <path>` (the core is `:micronaut-graphql-tools` under the standardized project names), a module is
// `group:name` (the core's artifact is `io.micronaut.graphql.tools:micronaut-graphql-tools`).
val checkNoGraphQLJava by tasks.registering {
    description = "Fails when a main classpath of this module contains graphql-java or the graphql-tools runtime."
    group = "verification"
    val components = listOf("compileClasspath", "runtimeClasspath").map { name ->
        configurations.named(name).map { configuration ->
            configuration.incoming.resolutionResult.allComponents.map { component ->
                when (val id = component.id) {
                    is ProjectComponentIdentifier -> "project ${id.projectPath}"
                    is ModuleComponentIdentifier -> "${id.group}:${id.module}"
                    else -> id.displayName
                }
            }
        }
    }
    inputs.property("components", providers.provider { components.flatMap { it.get() } })
    doLast {
        val forbidden = components.flatMap { it.get() }.filter {
            it.startsWith("com.graphql-java:") || it == "project :micronaut-graphql-tools" || it == "io.micronaut.graphql.tools:micronaut-graphql-tools"
        }
        check(forbidden.isEmpty()) { "graphql-tools-client must not depend on graphql-java or the graphql-tools runtime, found: $forbidden" }
    }
}
tasks.named("check") {
    dependsOn(checkNoGraphQLJava)
}

// The subscription client exists only with the Micronaut WebSocket module (#1073): the same test classes run on a class path without it,
// and only the spec that expects its absence runs there. The default test task leaves that spec out.
val absentWebSocketSpec = "*GraphQLWebSocketClientAbsentSpec"
tasks.test {
    filter.excludeTestsMatching(absentWebSocketSpec)
}
val testWithoutWebSocket by tasks.registering(Test::class) {
    description = "Runs the spec that expects no GraphQLWebSocketClient bean on a class path without the Micronaut WebSocket module."
    group = "verification"
    val test = sourceSets.test.get()
    testClassesDirs = test.output.classesDirs
    classpath = test.runtimeClasspath.filter { !it.name.startsWith("micronaut-websocket") }
    filter.includeTestsMatching(absentWebSocketSpec)
    shouldRunAfter(tasks.test)
}
tasks.named("check") {
    dependsOn(testWithoutWebSocket)
}

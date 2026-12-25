import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

// An observability module also serves an application that only has the GraphQL client, so it must not bring the server: an
// application with the server has to have a schema. The server is compile-only in such a module. The check reads the resolved
// components of the published runtime class path by their identifier.
val checkNoServer by tasks.registering {
    description = "Fails when the runtime class path of this module contains graphql-java or the graphql-tools runtime."
    group = "verification"
    val components = configurations.named("runtimeClasspath").map { configuration ->
        configuration.incoming.resolutionResult.allComponents.map { component ->
            when (val id = component.id) {
                is ProjectComponentIdentifier -> "project ${id.projectPath}"
                is ModuleComponentIdentifier -> "${id.group}:${id.module}"
                else -> id.displayName
            }
        }
    }
    inputs.property("components", components)
    doLast {
        val forbidden = components.get().filter {
            it.startsWith("com.graphql-java:") || it == "project :micronaut-graphql-tools" || it == "io.micronaut.graphql:micronaut-graphql"
        }
        check(forbidden.isEmpty()) { "${project.name} must not bring the server to its users, found: $forbidden" }
    }
}
tasks.named("check") {
    dependsOn(checkNoServer)
}

// The spec of such an application runs on a class path without the server, as that application has it; the other test classes need
// the server, so each task selects its class files.
val clientOnlySpec = "**/ClientWithoutServerSpec*"
tasks.named<Test>("test") {
    exclude(clientOnlySpec)
}
val testWithoutServer by tasks.registering(Test::class) {
    description = "Runs the spec of an application with only the client and this module, on a class path without the server."
    group = "verification"
    val test = project.extensions.getByType<SourceSetContainer>()["test"]
    testClassesDirs = test.output.classesDirs
    val server = Regex("(graphql-java|java-dataloader|micronaut-graphql-[0-9]).*")
    classpath = test.runtimeClasspath.filter { file ->
        val path = file.invariantSeparatorsPath
        !server.matches(file.name) && !path.contains("/graphql-tools/build/") && !path.contains("/graphql-tools-binding/build/")
    }
    include(clientOnlySpec)
    shouldRunAfter(tasks.named("test"))
}
tasks.named("check") {
    dependsOn(testWithoutServer)
}

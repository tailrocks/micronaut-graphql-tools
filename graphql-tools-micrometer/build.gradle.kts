plugins {
    id("io.micronaut.build.internal.graphql-tools-module")
    id("io.micronaut.build.internal.graphql-tools-no-server")
}

// Request metrics (Micrometer) of the executions. Micrometer is not a dependency of the module's consumers: it is compile-only here,
// and the observer bean exists only when the application has it and a MeterRegistry bean. The version comes from the
// micronaut-micrometer catalog.
dependencies {
    // compile-only: an application that only has the client uses this module too, and the server would need a schema there
    compileOnly(projects.micronautGraphqlTools)
    compileOnly(mnMicrometer.micronaut.micrometer.core)
    compileOnly(projects.micronautGraphqlToolsClient)

    testImplementation(projects.micronautGraphqlTools)
    testImplementation(mnTest.micronaut.test.spock)
    testImplementation(mn.micronaut.inject.groovy)
    testImplementation(mn.micronaut.inject.java)
    testImplementation(projects.micronautGraphqlToolsClient)
    testImplementation(libs.jetbrains.annotations)
    testImplementation(libs.archunit)
    testImplementation(mn.micronaut.http.client)
    testImplementation(mnMicrometer.micronaut.micrometer.core)
    testImplementation(mnMicrometer.micronaut.micrometer.annotation)
    testAnnotationProcessor(mn.micronaut.inject.java)
    testAnnotationProcessor(mnMicrometer.micronaut.micrometer.annotation)
    testRuntimeOnly(mn.micronaut.jackson.databind)
    testRuntimeOnly(mnSerde.micronaut.serde.jackson)
    testImplementation(mnLogging.logback.classic)
}

// DocsPageSpec reads the guide page of the module behind Gradle's back, so it is a declared input.
tasks.named<Test>("test") {
    val repositoryRoot = rootProject.layout.projectDirectory
    systemProperty("docs.root", repositoryRoot.asFile.absolutePath)
    inputs.files(repositoryRoot.file("src/main/docs/guide/observability.adoc"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("observabilityPage")
}

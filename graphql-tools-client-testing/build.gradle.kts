plugins {
    id("io.micronaut.build.internal.graphql-tools-module")
}

// The client test kit (#1804, #1821): a stub GraphQL server on the JDK HttpServer, for tests of code that calls a GraphQL server. The
// server, the replies, the matchers and the recorded requests need the JDK and the JSON tree API of Micronaut (JsonNode and JsonMapper
// appear in their signatures) and nothing else. The fixtures and the wire assertions take an OperationDescriptor and return a
// GraphQLResponse, so the client is an api dependency; KitArchitectureSpec lets only GraphQLFixtures and WireAssertions use it. No
// Micronaut server, no Netty, no graphql-java. JUnit is compile-only, because only the extension in the `junit` package uses it.
// Applications add the module with testImplementation.
dependencies {
    api(mn.micronaut.json.core)
    api(projects.micronautGraphqlToolsClient)
    compileOnly(mnTest.junit.jupiter.api)

    testImplementation(mnTest.micronaut.test.spock)
    // the end-to-end specs drive the real client against the stub, on the JDK transport and Micronaut Serialization
    testImplementation(mn.micronaut.http.client.jdk)
    testImplementation(mnSerde.micronaut.serde.jackson)
    testImplementation(libs.archunit)
    // the extension specs run JUnit Jupiter test classes through the launcher
    testImplementation("org.junit.jupiter:junit-jupiter-api")
    testImplementation("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly(mnLogging.logback.classic)
}

// The classes under src/test/java/.../fixtures are JUnit test classes that only the extension specs run, through the launcher.
// Some of them fail on purpose, so the Gradle test task must not discover them.
tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("fixture")
    }
    val repositoryRoot = rootProject.layout.projectDirectory
    systemProperty("docs.root", repositoryRoot.asFile.absolutePath)
    inputs.files(repositoryRoot.file("src/main/docs/guide/client/clientTesting.adoc"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("clientTestingPage")
    // DocsPageSpec also reads the module README and the sources whose Javadoc it checks
    inputs.files(layout.projectDirectory.file("README.md"), layout.projectDirectory.dir("src/main/java"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("documentedSources")
}

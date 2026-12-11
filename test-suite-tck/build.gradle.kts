plugins {
    id("io.micronaut.build.internal.graphql-tools-test-module")
}

// The execution-behaviour TCK (#53): the scenarios (schema, operations, expected responses) and the runner that the
// test-suite-java, test-suite-kotlin and test-suite-groovy suites run against their own fixtures. Nothing here is published.
//   src/main/resources/tck   the scenarios, one directory each; see CONTRIBUTING.md ("Adding a TCK scenario")
//   src/main/java            the runner: it starts the suite's application per scenario and compares raw HTTP responses
//   src/test                 checks of the scenario files themselves (well-formed, complete, listed)

dependencies {
    // The runner starts the application of the suite that runs it, so the suite provides the server and the JSON stack.
    api(mn.micronaut.runtime)
    api(mn.micronaut.json.core)
    // CustomizerTck calls the GraphQLInvocation bean of the suite and subscribes to its publisher, so it needs the transport's
    // interface and Reactor; the suite provides both at run time.
    compileOnly(mnGraphql.micronaut.graphql)
    compileOnly(mn.reactor)
    // The shared-cache reset check looks up the GraphQLSharedLoaderCache bean of the suite; the suite provides the library at run time.
    compileOnly(project(":micronaut-graphql-tools"))

    testImplementation(platform(libs.micronaut.platform))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // JsonDiffTest reads the scenario JSON through the JsonMapper bean; test-only, the module is not published.
    testRuntimeOnly(mn.micronaut.jackson.databind)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

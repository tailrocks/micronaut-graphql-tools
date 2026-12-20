plugins {
    id("io.micronaut.build.internal.graphql-tools-license")
    id("io.micronaut.application")
    id("com.gradleup.shadow")
    id("org.jetbrains.kotlin.jvm")
    id("com.google.devtools.ksp")
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(projects.micronautGraphqlTools)
    // The standard scalars: java.time, JSON and the extended scalars (#46)
    implementation(projects.micronautGraphqlToolsScalars)
    // The JSON codec of the application. The library no longer brings Jackson (#36), so the default stack declares it here.
    runtimeOnly(mn.micronaut.jackson.databind)
    // Aligns micronaut-websocket with micronaut-http-server (#1606): the Micronaut plugin's platform BOM manages it at 5.2.x, which has no
    // WebSocketMethods that the 5.3 server loads for a @ServerWebSocket bean, such as the graphql-transport-ws handler of the library.
    implementation(mn.micronaut.websocket)
    implementation(mnKotlin.micronaut.kotlin.runtime)
    implementation(mn.kotlin.stdlib)
    implementation(mn.kotlin.reflect)
    // suspend resolvers (#185): the library starts a coroutine only when this is on the classpath
    implementation(mn.kotlinx.coroutines.core)
    // Flow subscriptions (#181): the library adapts a Flow only when this is on the classpath
    implementation(mn.kotlinx.coroutines.reactive)
    ksp(mn.micronaut.inject.kotlin)
    kspTest(mn.micronaut.inject.kotlin)
    // the compile-time checks (#291): the processor registers the visitor, which KSP loads next to Micronaut's processor
    ksp(projects.micronautGraphqlToolsProcessor)
    // TCK fixtures use inherited resolver and marker contracts; their schemas are selected at runtime, so compile checks are off.
    kspTest(projects.micronautGraphqlToolsProcessor)
    runtimeOnly(mnLogging.logback.classic)
    testImplementation(mn.micronaut.http.client)
    // The graphql-binding management endpoint (#515) is served only with Micronaut Management on the classpath. Test scope: the application itself does not depend on it.
    testImplementation(mn.micronaut.management)
    testImplementation(projects.testSuiteTck) // the execution-behaviour TCK (#53)
    // Supported RxJava 2 and 3 return wrappers, shared with the library's contract tests.
    testImplementation(mnRxjava3.micronaut.rxjava3)
    testImplementation(mnRxjava2.micronaut.rxjava2)
    // The metrics and tracing modules and the libraries their tests observe with: the Micrometer and OpenTelemetry integrations of
    // Micronaut, and an in-memory span exporter (#24). Test scope: the application itself does not depend on them.
    testImplementation(projects.micronautGraphqlToolsMicrometer)
    testImplementation(projects.micronautGraphqlToolsOpentelemetry)
    testImplementation(mnMicrometer.micronaut.micrometer.core)
    testImplementation(mnTracing.micronaut.tracing.opentelemetry)
    testImplementation("io.opentelemetry:opentelemetry-sdk-testing")
    // the mapper of @Timed, which KSP gives to the test source set; it is not transitive because its dependencies include a second
    // Micronaut processor, and it needs Micrometer on the processor path
    ksp(mnMicrometer.micronaut.micrometer.annotation) { isTransitive = false }
    ksp(mnMicrometer.micrometer.core)
    // newer KSP releases no longer give kspTest the processors of ksp, and the test source set holds the @Timed resolver
    kspTest(mnMicrometer.micronaut.micrometer.annotation) { isTransitive = false }
    kspTest(mnMicrometer.micrometer.core)
    // The upload module: the Upload scalar and the multipart route, tested with a real multipart client (#47). Test scope: the application
    // itself does not depend on it.
    testImplementation(projects.micronautGraphqlToolsUpload)
    // The in-process tester: runs documents against the application's GraphQL bean in a test. Test scope: the application itself does not depend
    // on it, and as test-time code it has no native test.
    testImplementation(projects.micronautGraphqlToolsTesting)
    // The security module and Micronaut Security: the principal in the context, @Secured on resolvers and the root fields hook, tested with
    // a real HTTP and WebSocket client. Test scope: the application itself does not depend on them.
    testImplementation(projects.micronautGraphqlToolsSecurity)
    testImplementation(mnSecurity.micronaut.security)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("example.Application")
}

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

// The Micronaut BOM pins kotlin-stdlib and kotlin-reflect to the Kotlin it was built with. Code compiled by a newer Kotlin needs the matching runtime library
// (its coroutine debug metadata and its helper classes), so the runtime follows the compiler plugin, which keeps the canary on the newest Kotlin honest.
configurations.matching { !it.name.startsWith("ksp") }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && (requested.name.startsWith("kotlin-stdlib") || requested.name == "kotlin-reflect")) {
            useVersion(org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion(logger))
            because("the runtime library follows the Kotlin compiler plugin")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
        javaParameters.set(true)
    }
}

graalvmNative.toolchainDetection = false
// Netty 4.2 on Java 25 releases direct buffers through a shared arena. An image without shared-arena support throws on the event-loop
// thread that releases a buffer, and that thread never terminates (#568).
graalvmNative.binaries.configureEach { buildArgs.add("-H:+SharedArenaSupport") }

micronaut {
    // The platform version: micronaut-build reads `micronaut` as the core BOM version, which has no platform of the same number.
    version.set(libs.versions.micronaut.platform)
    runtime("netty")
    testRuntime("junit5")
    processing {
        incremental(true)
        annotations("example.*")
    }
}

tasks.named<io.micronaut.gradle.docker.NativeImageDockerfile>("dockerfileNative") {
    jdkVersion = "25"
}

// The directory that the checks read the schema from. KSP does not track the schema files by itself: they are an input of its tasks,
// so that a schema edit reruns them. `module.dir` is the project directory: a compilation that forgot the options in the same JVM
// fails instead of reading these.
val graphqlSchemaDirs = files("src/main/resources")
// Test fixtures span TCK schemas selected at runtime, so the visitor records inherited contracts without checking them against
// the single application schema used by main.
tasks.matching { it.name == "kspTestKotlin" }.configureEach {
    (this as com.google.devtools.ksp.gradle.KspAATask).commandLineArgumentProviders.add(
        CommandLineArgumentProvider { listOf("micronaut.graphql.tools.processor.checks=false") })
}
// The directory of the KSP output of the test source set, which IntrospectionEntriesTest checks (#566).
tasks.withType<Test>().configureEach {
    systemProperty("ksp.test.output", layout.buildDirectory.dir("generated/ksp/test").get().asFile.absolutePath)
}
// The directories are passed relative to the module, which the processor resolves; the drift fixture keeps the absolute form, so
// that both forms are covered. The fixture of the unresolved directories (#1185) sets its own.
val moduleDirectory: File = layout.projectDirectory.asFile
fun relativeToModule(file: File): String = moduleDirectory.toPath().relativize(file.toPath()).toString()
ksp {
    arg("micronaut.graphql.tools.processor.module.dir", moduleDirectory.absolutePath)
}
tasks.matching { it.name.startsWith("ksp") && it.name.endsWith("Kotlin") && it.name != "kspUnresolvedDirsFixtureKotlin" }.configureEach {
    val absolute = name == "kspDriftFixtureKotlin"
    (this as com.google.devtools.ksp.gradle.KspAATask).commandLineArgumentProviders.add(CommandLineArgumentProvider {
        listOf("micronaut.graphql.tools.processor.schema.dirs=" +
            graphqlSchemaDirs.files.joinToString(File.pathSeparator) { if (absolute) it.absolutePath else relativeToModule(it) })
    })
}
tasks.matching { it.name.startsWith("ksp") && it.name.endsWith("Kotlin") }.configureEach {
    inputs.files(graphqlSchemaDirs).withPropertyName("graphqlSchemaDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}

// The resolver fixtures of the constraint-violations scenario (#468) and the @GraphQLModels fixtures of #528, compiled with
// Micronaut Validation's processor and the graphql-tools processor of `main` in a source set of their own: Micronaut Validation's
// processor re-annotates every class that has @Introspected through a meta-annotation, and the graphql-tools processor puts the
// classes of @GraphQLModels back. The output is on the test classpath. The validation artifacts are not in the `mn` catalog (the
// platform BOM manages them), so no version here.
val validationFixtures: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations {
    named(validationFixtures.implementationConfigurationName) { extendsFrom(implementation.get()) }
}
dependencies {
    "validationFixturesImplementation"(mnValidation.micronaut.validation)
    "kspValidationFixtures"(mn.micronaut.inject.kotlin)
    "kspValidationFixtures"(mnValidation.micronaut.validation.processor)
    "kspValidationFixtures"(projects.micronautGraphqlToolsProcessor)
    testImplementation(validationFixtures.output)
    testImplementation(mnValidation.micronaut.validation)
}
// The resolvers of this source set are completed by a schema customizer, so the schema checks are off here.
tasks.matching { it.name == "kspValidationFixturesKotlin" }.configureEach {
    (this as com.google.devtools.ksp.gradle.KspAATask).commandLineArgumentProviders.add(
        CommandLineArgumentProvider { listOf("micronaut.graphql.tools.processor.checks=false") })
}

// The Micronaut Serialization stack: the library's GraphQL client needs Micronaut Serialization, and micronaut-serde-jackson makes its
// JsonMapper win over the Jackson databind of this application, so the two stacks cannot share a classpath (test-suite-serde has the
// same rule). The tests that call the application with the client, and the declarative clients with their result models, are in the
// source set `serdeTest`, which has its own task; `test` keeps the Jackson databind stack. KSP checks each operation of a declarative
// client against the schema of the application (the reserved client schema `server`, documents in src/serdeTest/graphql/client/server)
// and compiles it.
val serdeTest: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations {
    named(serdeTest.implementationConfigurationName) { extendsFrom(implementation.get()) }
}
dependencies {
    "serdeTestImplementation"(projects.micronautGraphqlToolsClient)
    // the stub server of the client examples (StubServerClientTest)
    "serdeTestImplementation"(projects.micronautGraphqlToolsClientTesting)
    "serdeTestImplementation"(projects.micronautGraphqlToolsMicrometer)
    "serdeTestImplementation"(projects.micronautGraphqlToolsOpentelemetry)
    "serdeTestImplementation"(mnMicrometer.micronaut.micrometer.core)
    "serdeTestImplementation"(mnTracing.micronaut.tracing.opentelemetry)
    "serdeTestImplementation"(mnTracing.micronaut.tracing.opentelemetry.http)
    "serdeTestImplementation"("io.opentelemetry:opentelemetry-sdk-testing")
    "serdeTestImplementation"(mnSerde.micronaut.serde.jackson)
    "serdeTestImplementation"(mn.micronaut.http.client)
    // the subscriptions of the client: the WebSocket client and the server of the synthetic subscription endpoint, and Reactor to consume a stream in a test
    "serdeTestImplementation"(mn.micronaut.websocket)
    "serdeTestImplementation"(mn.reactor)
    "serdeTestImplementation"(mn.micronaut.retry)
    "serdeTestImplementation"(mnTest.micronaut.test.junit5)
    "kspSerdeTest"(mn.micronaut.inject.kotlin)
    "kspSerdeTest"(mnSerde.micronaut.serde.processor)
    "kspSerdeTest"(projects.micronautGraphqlToolsProcessor)
    "serdeTestRuntimeOnly"(mnLogging.logback.classic)
    "serdeTestRuntimeOnly"("org.junit.jupiter:junit-jupiter-engine")
    "serdeTestRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}
val graphqlClientDirs = files("src/serdeTest/graphql/client")
tasks.matching { it.name == "kspSerdeTestKotlin" }.configureEach {
    inputs.files(graphqlClientDirs).withPropertyName("graphqlClientDirs").withPathSensitivity(PathSensitivity.RELATIVE)
    (this as com.google.devtools.ksp.gradle.KspAATask).commandLineArgumentProviders.add(CommandLineArgumentProvider {
        listOf("micronaut.graphql.tools.processor.client.dirs=" + graphqlClientDirs.files.joinToString(File.pathSeparator) { relativeToModule(it) },
            "micronaut.graphql.tools.processor.client.checks=true")
    })
}
val serdeTestTask = tasks.register<Test>("serdeTest") {
    description = "Runs the tests on the Micronaut Serialization stack: the library client against this application."
    group = "verification"
    testClassesDirs = serdeTest.output.classesDirs
    classpath = serdeTest.runtimeClasspath
    useJUnitPlatform()
    shouldRunAfter(tasks.named("test"))
}
tasks.named("check") { dependsOn(serdeTestTask) }
// The generated client models (#673) are Java sources that javac compiles with the processors of Micronaut Serialization, like any Java code of
// an application; the checks of the generated declarative client read the same documents and schema as the hand-written ones.
dependencies {
    "serdeTestAnnotationProcessor"(mn.micronaut.inject.java)
    "serdeTestAnnotationProcessor"(mnSerde.micronaut.serde.processor)
    "serdeTestAnnotationProcessor"(projects.micronautGraphqlToolsProcessor)
}
tasks.named<JavaCompile>(serdeTest.compileJavaTaskName) {
    options.compilerArgs.addAll(listOf("-Amicronaut.graphql.tools.processor.checks=true",
        "-Amicronaut.graphql.tools.processor.schema.dirs=" + relativeToModule(file("src/main/resources")),
        "-Amicronaut.graphql.tools.processor.client.dirs=" + graphqlClientDirs.files.joinToString(File.pathSeparator) { relativeToModule(it) },
        "-Amicronaut.graphql.tools.processor.client.checks=true",
        "-Amicronaut.graphql.tools.processor.module.dir=" + projectDir.absolutePath))
    inputs.files(graphqlClientDirs).withPropertyName("graphqlClientDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}
apply(from = rootProject.file("config/generated-client-models.gradle.kts"))
// The same tests on the JDK HTTP client: the Netty HTTP client is removed from the class path, because both registries are primary and
// the Netty client wins whenever it is present. HttpClientImplementationTest asserts the implementation that the task selects.
val serdeTestJdkRuntime = configurations.create("serdeTestJdkRuntimeClasspath") {
    isCanBeConsumed = false
    extendsFrom(configurations.getByName(serdeTest.implementationConfigurationName), configurations.getByName(serdeTest.runtimeOnlyConfigurationName))
    exclude(group = "io.micronaut", module = "micronaut-http-client")
    attributes {
        configurations.getByName(serdeTest.runtimeClasspathConfigurationName).attributes.keySet().forEach { key ->
            @Suppress("UNCHECKED_CAST")
            attribute(key as Attribute<Any>, configurations.getByName(serdeTest.runtimeClasspathConfigurationName).attributes.getAttribute(key)!!)
        }
    }
}
dependencies {
    "serdeTestJdkRuntimeClasspath"(mn.micronaut.http.client.jdk)
}
val serdeTestJdkTask = tasks.register<Test>("serdeTestJdk") {
    description = "Runs the tests of serdeTest on the JDK HTTP client instead of the Netty HTTP client."
    group = "verification"
    testClassesDirs = serdeTest.output.classesDirs
    classpath = files(serdeTest.output, sourceSets.main.get().output, serdeTestJdkRuntime)
    systemProperty("graphql.test.http-client", "jdk")
    useJUnitPlatform()
    shouldRunAfter(serdeTestTask)
}
tasks.named("check") { dependsOn(serdeTestJdkTask) }
// The JDK transport on the floor of the core line (#1522): the io.micronaut modules at micronaut-core-floor, as testOnCoreFloor of the client.
// This is the class path of a consumer on the floor. Only the native binary below and the JVM task serdeTestJdkOnCoreFloor run it; the JVM task is for a local check.
val serdeTestJdkFloorRuntime = configurations.create("serdeTestJdkFloorRuntimeClasspath") {
    description = "The JDK transport class path of serdeTest with the io.micronaut modules at the floor of the core line."
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(serdeTestJdkRuntime)
    attributes {
        serdeTestJdkRuntime.attributes.keySet().forEach { key ->
            @Suppress("UNCHECKED_CAST")
            attribute(key as Attribute<Any>, serdeTestJdkRuntime.attributes.getAttribute(key)!!)
        }
    }
    resolutionStrategy.eachDependency {
        if (requested.group == "io.micronaut" && !requested.name.endsWith("-bom")) { // the BOM would only move third-party versions
            useVersion(libs.versions.micronaut.core.floor.get())
            because("a consumer on the floor of the core line runs the client on that core")
        }
    }
}
val serdeTestJdkOnCoreFloorTask = tasks.register<Test>("serdeTestJdkOnCoreFloor") {
    description = "Runs the tests of serdeTestJdk with the io.micronaut modules at the floor of the core line."
    group = "verification"
    testClassesDirs = serdeTest.output.classesDirs
    classpath = files(serdeTest.output, sourceSets.main.get().output, serdeTestJdkFloorRuntime)
    systemProperty("graphql.test.http-client", "jdk")
    systemProperty("graphql.test.core-floor", "true")
    useJUnitPlatform()
    shouldRunAfter(serdeTestJdkTask)
}

graalvmNative.registerTestBinary("serdeTest") {
    usingSourceSet(serdeTest)
    forTestTask(serdeTestTask)
}
// The test binary takes the class path of the `test` source set by default, which has the Jackson databind stack and no client: the
// class path of this binary is the runtime class path of `serdeTest`, with the JUnit launcher of the native build tools, which the
// plugin resolves in `nativeImageSerdeTestClasspathInternal`.
graalvmNative.binaries.named("serdeTest") {
    classpath.setFrom(serdeTest.runtimeClasspath, serdeTest.output, provider {
        configurations.getByName("nativeImageSerdeTestClasspathInternal").filter { it.path.contains("org.graalvm.buildtools") }
    })
}

// The JDK transport on the floor of the core line (#1522): the same test classes on the class path of serdeTestJdkOnCoreFloor, in a native image.
// The cookie tests of the JDK transport run only here and in serdeTestJdk (the property selects the transport); HttpClientImplementationTest
// fails when the image has the Netty client instead. The image gets the property as a run argument (systemProperties of the binary would be a build-time option), so a run never falls back to the Netty client.
// The binary name ends in "Test": the plugin names the run task of a test binary after the binary only then (nativeSerdeJdkTest).
graalvmNative.registerTestBinary("serdeJdkTest") {
    usingSourceSet(serdeTest)
    forTestTask(serdeTestJdkTask)
}
graalvmNative.binaries.named("serdeJdkTest") {
    classpath.setFrom(serdeTest.output, sourceSets.main.get().output, serdeTestJdkFloorRuntime, provider {
        configurations.getByName("nativeImageSerdeJdkTestClasspathInternal").filter { it.path.contains("org.graalvm.buildtools") }
    })
    runtimeArgs.add("-Dgraphql.test.http-client=jdk")
    runtimeArgs.add("-Dgraphql.test.core-floor=true")
}

// A class that drifts from the schema on purpose, compiled with the processor and the options of `main`: driftFixtureTest asserts
// that the compilation fails with the expected `[code] coordinate` line. The fixture's schema adds a field to Query, which only
// that compilation reads.
val driftSchemaDirs = files("src/driftFixture/resources")
val driftFixture: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
// driftWarningTest compiles the fixture without the drifted class, so that the compilation succeeds and prints the warning. KSP reads
// the source roots of the source set, not its patterns, so that build compiles a copy of the fixture sources without the class.
val driftWarningSources = tasks.register<Sync>("driftWarningSources") {
    from("src/driftFixture/kotlin") { exclude("**/DriftedSearchProfileQuery.kt") }
    into(layout.buildDirectory.dir("driftWarningSources"))
}
if (providers.gradleProperty("driftWarningsOnly").isPresent) {
    driftFixture.kotlin.setSrcDirs(listOf(driftWarningSources))
    tasks.matching { it.name == "kspDriftFixtureKotlin" || it.name == "compileDriftFixtureKotlin" }.configureEach {
        dependsOn(driftWarningSources)
    }
}
configurations {
    named(driftFixture.implementationConfigurationName) { extendsFrom(implementation.get()) }
    named("kspDriftFixture") { extendsFrom(configurations.getByName("ksp")) }
}
extra["driftCompileTask"] = "compileDriftFixtureKotlin"
extra["driftFailingTask"] = "kspDriftFixtureKotlin"
// the processor classpath of the fixture is an input of its KSP task, which Gradle builds next to the source set
tasks.matching { it.name == "kspDriftFixtureKotlin" }.configureEach {
    (this as com.google.devtools.ksp.gradle.KspAATask).commandLineArgumentProviders.add(CommandLineArgumentProvider {
        listOf("micronaut.graphql.tools.processor.schema.dirs=" +
            (graphqlSchemaDirs + driftSchemaDirs).files.joinToString(File.pathSeparator) { it.absolutePath })
    })
}
extra["driftInputs"] = files(fileTree("src/driftFixture"), driftFixture.compileClasspath,
    provider { tasks.getByName("kspDriftFixtureKotlin").inputs.files }, graphqlSchemaDirs, driftSchemaDirs)

// A schema directory and a client directory that do not resolve fail the build (#1185): the same relative options as `main` and
// `serdeTest`, with one of the two directories pointing nowhere. `graphqlUnresolvedDir` (schema or client) selects which one; the
// tasks `unresolvedSchemaDirTest` and `unresolvedClientDirTest` assert the failure in a build of their own.
val unresolvedDirsFixture: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations {
    named(unresolvedDirsFixture.implementationConfigurationName) { extendsFrom(configurations.getByName(serdeTest.implementationConfigurationName)) }
    named("kspUnresolvedDirsFixture") { extendsFrom(configurations.getByName("kspSerdeTest")) }
}
val graphqlUnresolvedDir = providers.gradleProperty("graphqlUnresolvedDir")
tasks.matching { it.name == "kspUnresolvedDirsFixtureKotlin" }.configureEach {
    val unresolved = graphqlUnresolvedDir.orNull
    val schemaDirs = files(if (unresolved == "schema") "src/unresolved/schema" else "src/main/resources")
    val clientDirs = files(if (unresolved == "client") "src/unresolved/client" else "src/unresolvedDirsFixture/graphql/client")
    inputs.files(schemaDirs, clientDirs).withPropertyName("graphqlDirs").withPathSensitivity(PathSensitivity.RELATIVE)
    (this as com.google.devtools.ksp.gradle.KspAATask).commandLineArgumentProviders.add(CommandLineArgumentProvider {
        listOf("micronaut.graphql.tools.processor.checks=true",
            "micronaut.graphql.tools.processor.schema.dirs=" + schemaDirs.files.joinToString(File.pathSeparator) { relativeToModule(it) },
            "micronaut.graphql.tools.processor.client.dirs=" + clientDirs.files.joinToString(File.pathSeparator) { relativeToModule(it) },
            "micronaut.graphql.tools.processor.client.checks=true")
    })
}
extra["unresolvedDirsCompileTask"] = "compileUnresolvedDirsFixtureKotlin"
extra["unresolvedDirsFailingTask"] = "kspUnresolvedDirsFixtureKotlin"
extra["unresolvedDirsInputs"] = files(fileTree("src/unresolvedDirsFixture"), unresolvedDirsFixture.compileClasspath,
    provider { tasks.getByName("kspUnresolvedDirsFixtureKotlin").inputs.files }, graphqlSchemaDirs)
apply(from = rootProject.file("config/drift-fixture.gradle.kts"))

// The schema index of the discovery test (SchemaDiscoveryTest): a native image cannot list a classpath directory, so the
// wildcard location reads this file. The same task is in the Schema page of the guide.
val graphqlSchemaIndex = tasks.register("graphqlSchemaIndex") {
    val schemaFiles = fileTree("src/test/resources") { include("discovery/**/*.graphqls") }
    val output = layout.buildDirectory.dir("generated/graphql-index")
    inputs.files(schemaFiles).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)
    doLast {
        val index = output.get().file("META-INF/micronaut-graphql-tools/schema-index.txt").asFile
        index.parentFile.mkdirs()
        index.writeText(schemaFiles.files.map { it.relativeTo(file("src/test/resources")).invariantSeparatorsPath }
            .sorted().joinToString("\n", prefix = "# GraphQL schema files\n", postfix = "\n"))
    }
}
sourceSets.test { resources.srcDir(graphqlSchemaIndex) }

apply(from = rootProject.file("config/compile-time-report.gradle.kts"))

plugins {
    id("io.micronaut.build.internal.graphql-tools-license")
    id("io.micronaut.application")
    id("com.gradleup.shadow")
    groovy
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(projects.micronautGraphqlTools)
    // The standard scalars: java.time, JSON and the extended scalars (#46)
    implementation(projects.micronautGraphqlToolsScalars)
    // the compile-time checks (#291): the Groovy compiler loads the visitor from its compile classpath
    compileOnly(projects.micronautGraphqlToolsProcessor)
    // TCK fixtures use inherited resolver and marker contracts; their schemas are selected at runtime, so compile checks are off.
    testCompileOnly(projects.micronautGraphqlToolsProcessor)
    // The JSON codec of the application. The library no longer brings Jackson (#36), so the default stack declares it here.
    runtimeOnly(mn.micronaut.jackson.databind)
    // The Groovy runtime of the application classes. Nothing else puts it on the runtime classpath: the tests got it from
    // Spock, so the application itself (run, shadowJar) was missing it.
    implementation(mn.groovy)
    // Aligns micronaut-websocket with micronaut-http-server (#1606): the Micronaut plugin's platform BOM manages it at 5.2.x, which has no
    // WebSocketMethods that the 5.3 server loads for a @ServerWebSocket bean (the application's own example.smoke.SmokeSubscriptionEndpoint
    // and the library's handlers): the native executable died at startup in ServerWebSocketProcessor.
    implementation(mn.micronaut.websocket)
    runtimeOnly(mnLogging.logback.classic)
    testImplementation(mnTest.micronaut.test.spock)
    testImplementation(mn.micronaut.http.client)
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
    testImplementation(mnMicrometer.micronaut.micrometer.annotation)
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
}

graalvmNative.toolchainDetection = false
// Netty 4.2 on Java 25 releases direct buffers through a shared arena. An image without shared-arena support throws on the event-loop
// thread that releases a buffer, and that thread never terminates (#568).
graalvmNative.binaries.configureEach { buildArgs.add("-H:+SharedArenaSupport") }

application {
    mainClass.set("example.Application")
}

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

micronaut {
    // The platform version: micronaut-build reads `micronaut` as the core BOM version, which has no platform of the same number.
    version.set(libs.versions.micronaut.platform)
    runtime("netty")
    testRuntime("spock2")
    processing {
        incremental(true)
        annotations("example.*")
    }
}

// The resolver fixtures of the constraint-violations scenario (#468) and the @GraphQLModels fixtures of #528, compiled with
// Micronaut Validation's processor and the graphql-tools processor of `main` in a source set of their own: Micronaut Validation's
// processor re-annotates every class that has @Introspected through a meta-annotation, and the graphql-tools processor puts the
// classes of @GraphQLModels back. The output is on the test classpath. The validation artifacts are not in the `mn` catalog (the
// platform BOM manages them), so no version here. The resolvers of this source set are completed by a schema customizer, so the
// schema checks are off here.
val validationFixtures: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations {
    named(validationFixtures.implementationConfigurationName) { extendsFrom(implementation.get()) }
    named(validationFixtures.compileOnlyConfigurationName) { extendsFrom(configurations.testCompileOnly.get()) }
}
dependencies {
    "validationFixturesImplementation"(mnValidation.micronaut.validation)
    "validationFixturesCompileOnly"(mnValidation.micronaut.validation.processor)
    "validationFixturesCompileOnly"(projects.micronautGraphqlToolsProcessor)
    testImplementation(validationFixtures.output)
    testImplementation(mnValidation.micronaut.validation)
}
tasks.named<GroovyCompile>(validationFixtures.getCompileTaskName("groovy")) {
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.checks=false")
}

// The Micronaut BOMs manage Groovy 4.0.28, which cannot read JDK 27 class files; 4.0.33 is the newest 4.0.x.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.apache.groovy") {
            useVersion(libs.versions.groovy.get())
            because("Groovy 4.0.33 reads JDK 27 class files; the BOM's 4.0.28 does not")
        }
    }
}

// The directory that the checks read the schema from. The Groovy compiler reads its options from system properties, so it runs in
// its own JVM (the default). Gradle does not track the schema files by itself: they are an input of the task, so that a schema edit
// recompiles. `module.dir` is the project directory: a compilation that forgot the options in the same JVM fails instead of reading these.
val graphqlSchemaDirs = files("src/main/resources")
// The directories are passed relative to the module, which the processor resolves; the drift fixture keeps the absolute form, so
// that both forms are covered.
val moduleDirectory: File = layout.projectDirectory.asFile
fun relativeToModule(file: File): String = moduleDirectory.toPath().relativize(file.toPath()).toString()
fun GroovyCompile.checkSchema(absolute: Boolean = false, schemaDirs: FileCollection = graphqlSchemaDirs) {
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.schema.dirs=" +
        schemaDirs.files.joinToString(File.pathSeparator) { if (absolute) it.absolutePath else relativeToModule(it) })
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.module.dir=" + layout.projectDirectory.asFile.absolutePath)
    inputs.files(schemaDirs).withPropertyName("graphqlSchemaDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}
tasks.named<GroovyCompile>("compileGroovy") { checkSchema() }
tasks.named<GroovyCompile>("compileTestGroovy") {
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.checks=false")
}

// The Micronaut Serialization stack: the library's GraphQL client needs Micronaut Serialization, and micronaut-serde-jackson makes its
// JsonMapper win over the Jackson databind of this application, so the two stacks cannot share a classpath (test-suite-serde has the
// same rule). The tests that call the application with the client, and the declarative clients with their result models, are in the
// source set `serdeTest`, which has its own task; `test` keeps the Jackson databind stack. The Groovy compiler checks each operation of a
// declarative client against the schema of the application (the reserved client schema `server`, documents in
// src/serdeTest/graphql/client/server) and compiles it.
val serdeTest: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations {
    named(serdeTest.implementationConfigurationName) { extendsFrom(implementation.get()) }
    named(serdeTest.compileOnlyConfigurationName) { extendsFrom(configurations.testCompileOnly.get()) }
}
dependencies {
    "serdeTestImplementation"(projects.micronautGraphqlToolsClient)
    // the stub server of the client examples (StubServerClientTest)
    "serdeTestImplementation"(projects.micronautGraphqlToolsClientTesting)
    "serdeTestImplementation"(projects.micronautGraphqlToolsMicrometer)
    "serdeTestImplementation"(mnMicrometer.micronaut.micrometer.core)
    "serdeTestImplementation"(mnSerde.micronaut.serde.jackson)
    "serdeTestImplementation"(mn.micronaut.http.client)
    // the subscriptions of the client: the WebSocket client and the server of the synthetic subscription endpoint, and Reactor to consume a stream in a test
    "serdeTestImplementation"(mn.micronaut.websocket)
    "serdeTestImplementation"(mn.reactor)
    "serdeTestImplementation"(mn.micronaut.retry)
    // the OpenTelemetry API: TracePropagationTest puts a span and baggage in the current context, which the builder client reads
    "serdeTestImplementation"("io.opentelemetry:opentelemetry-api")
    "serdeTestImplementation"(mnTest.micronaut.test.spock)
    "serdeTestCompileOnly"(mnSerde.micronaut.serde.processor)
    "serdeTestCompileOnly"(projects.micronautGraphqlToolsProcessor)
    "serdeTestRuntimeOnly"(mnLogging.logback.classic)
    "serdeTestRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}
val graphqlClientDirs = files("src/serdeTest/graphql/client")
tasks.named<GroovyCompile>(serdeTest.getCompileTaskName("groovy")) {
    checkSchema()
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.client.dirs=" +
        graphqlClientDirs.files.joinToString(File.pathSeparator) { relativeToModule(it) })
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.client.checks=true")
    inputs.files(graphqlClientDirs).withPropertyName("graphqlClientDirs").withPathSensitivity(PathSensitivity.RELATIVE)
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
// an application; the checks of the generated declarative client read the same documents and schema as the hand-written ones. The Groovy
// tests call the compiled classes.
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

// A class that drifts from the schema on purpose, compiled with the processor and the options of `main`: driftFixtureTest asserts
// that the compilation fails with the expected `[code] coordinate` line.
val driftFixture: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
// driftWarningTest compiles the fixture without the drifted class, so that the compilation succeeds and prints the warning
if (providers.gradleProperty("driftWarningsOnly").isPresent) {
    driftFixture.groovy.exclude("**/DriftedSearchProfileQuery.groovy")
}
configurations {
    named(driftFixture.implementationConfigurationName) { extendsFrom(implementation.get()) }
    named(driftFixture.compileOnlyConfigurationName) { extendsFrom(compileOnly.get()) }
}
// The fixture's schema adds a field to Query, which only that compilation reads.
val driftSchemaDirs = files("src/driftFixture/resources")
tasks.named<GroovyCompile>(driftFixture.getCompileTaskName("groovy")) { checkSchema(absolute = true, schemaDirs = graphqlSchemaDirs + driftSchemaDirs) }
extra["driftCompileTask"] = driftFixture.getCompileTaskName("groovy")
extra["driftFailingTask"] = driftFixture.getCompileTaskName("groovy")
extra["driftInputs"] = files(fileTree("src/driftFixture"), driftFixture.compileClasspath, graphqlSchemaDirs, driftSchemaDirs)

// A schema directory and a client directory that do not resolve fail the build (#1185): the same relative options as `main` and
// `serdeTest`, with one of the two directories pointing nowhere. `graphqlUnresolvedDir` (schema or client) selects which one; the
// tasks `unresolvedSchemaDirTest` and `unresolvedClientDirTest` assert the failure in a build of their own.
val unresolvedDirsFixture: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations {
    named(unresolvedDirsFixture.implementationConfigurationName) { extendsFrom(configurations.getByName(serdeTest.implementationConfigurationName)) }
    named(unresolvedDirsFixture.compileOnlyConfigurationName) { extendsFrom(configurations.getByName(serdeTest.compileOnlyConfigurationName)) }
}
val graphqlUnresolvedDir = providers.gradleProperty("graphqlUnresolvedDir")
val unresolvedSchemaDirs = files(if (graphqlUnresolvedDir.orNull == "schema") "src/unresolved/schema" else "src/main/resources")
val unresolvedClientDirs = files(if (graphqlUnresolvedDir.orNull == "client") "src/unresolved/client" else "src/unresolvedDirsFixture/graphql/client")
tasks.named<GroovyCompile>(unresolvedDirsFixture.getCompileTaskName("groovy")) {
    checkSchema(schemaDirs = unresolvedSchemaDirs)
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.client.dirs=" +
        unresolvedClientDirs.files.joinToString(File.pathSeparator) { relativeToModule(it) })
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.client.checks=true")
    inputs.files(unresolvedClientDirs).withPropertyName("graphqlClientDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}
extra["unresolvedDirsCompileTask"] = unresolvedDirsFixture.getCompileTaskName("groovy")
extra["unresolvedDirsInputs"] = files(fileTree("src/unresolvedDirsFixture"), unresolvedDirsFixture.compileClasspath, graphqlSchemaDirs)
apply(from = rootProject.file("config/drift-fixture.gradle.kts"))

// invokedynamic call sites (Groovy's default) fail to bootstrap in a native image (IndyInterface.make throws a NullPointerException).
tasks.named<GroovyCompile>("compileGroovy") {
    groovyOptions.optimizationOptions = (groovyOptions.optimizationOptions ?: mutableMapOf()).apply { put("indy", false) }
}

// Groovy compiles every closure to a synthetic class whose name carries the holder class and the method, such as `example.data.BookRepository$_findById_closure1`,
// and the call of a closure reflects over it. A hand-written list of those names broke on any rename, so the native metadata of the closures
// is written from the compiled classes: a rename of a holder class or a method follows.
val closureReflectConfig = layout.buildDirectory.dir("generated/native-image")
val generateClosureReflectConfig by tasks.registering {
    description = "Writes the reflection metadata of the compiled Groovy closure classes."
    val classes = sourceSets.main.get().output.classesDirs
    inputs.files(classes).withPropertyName("classes").withPathSensitivity(PathSensitivity.RELATIVE)
    val config = closureReflectConfig.map { it.file("META-INF/native-image/example/test-suite-groovy-closures/reflect-config.json") }
    outputs.dir(closureReflectConfig)
    dependsOn(tasks.named("compileGroovy"))
    doLast {
        val closure = Regex("""[$]_[\w$]*_closure\d+$""")
        val names = classes.files.filter { it.isDirectory }.flatMap { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "class" }
                .map { it.relativeTo(dir).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.') }
                .filter { closure.containsMatchIn(it) }.toList()
        }.sorted()
        check(names.isNotEmpty()) { "no Groovy closure class found in ${classes.files}" }
        val json = names.joinToString(",\n", "[\n", "\n]\n") { """  {"name": "$it", "allDeclaredMethods": true}""" }
        config.get().asFile.apply { parentFile.mkdirs() }.writeText(json)
    }
}
sourceSets.main { resources.srcDir(generateClosureReflectConfig.map { closureReflectConfig }) }

// The client smoke test (#681): an executable that runs the scenarios of the client tests of `serdeTest` on the Micronaut Serialization
// stack. Spock cannot run natively, so the executable is built as a native image of its own (the client classes of `serdeTest` and the
// classes of the application are on its class path) and `nativeSmokeTest` runs it against the native executable of the application.
val clientSmoke: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output + serdeTest.output
    runtimeClasspath += sourceSets.main.get().output + serdeTest.output
}
configurations {
    named(clientSmoke.implementationConfigurationName) { extendsFrom(implementation.get()) }
    named(clientSmoke.compileOnlyConfigurationName) { extendsFrom(configurations.testCompileOnly.get()) }
}
dependencies {
    "clientSmokeImplementation"(projects.micronautGraphqlToolsClient)
    "clientSmokeImplementation"(projects.micronautGraphqlToolsMicrometer)
    "clientSmokeImplementation"(projects.micronautGraphqlToolsOpentelemetry)
    "clientSmokeImplementation"(mnMicrometer.micronaut.micrometer.core)
    "clientSmokeImplementation"(mnTracing.micronaut.tracing.opentelemetry)
    "clientSmokeImplementation"(mnTracing.micronaut.tracing.opentelemetry.http)
    "clientSmokeImplementation"("io.opentelemetry:opentelemetry-sdk-testing")
    "clientSmokeImplementation"(mnSerde.micronaut.serde.jackson)
    "clientSmokeImplementation"(mn.micronaut.http.client)
    "clientSmokeImplementation"(mn.micronaut.retry)
    // the subscriptions of the client: the WebSocket client and Reactor to collect a stream
    "clientSmokeImplementation"(mn.micronaut.websocket)
    "clientSmokeImplementation"(mn.reactor)
    "clientSmokeCompileOnly"(mnSerde.micronaut.serde.processor)
    "clientSmokeRuntimeOnly"(mnLogging.logback.classic)
    // the result classes nested in the specs of `serdeTest` are compiled against Spock, and the image builder parses them
    "clientSmokeRuntimeOnly"(mnTest.micronaut.test.spock)
}
// The client smoke test runs the classes of `serdeTest` in an image, so those are compiled without invokedynamic too.
tasks.named<GroovyCompile>(clientSmoke.getCompileTaskName("groovy")) {
    // the client interfaces of serdeTest are compiled first, and the class path of this task is their output
    dependsOn(tasks.named(serdeTest.classesTaskName))
}
listOf(serdeTest, clientSmoke).forEach { sourceSet ->
    tasks.named<GroovyCompile>(sourceSet.getCompileTaskName("groovy")) {
        groovyOptions.optimizationOptions = (groovyOptions.optimizationOptions ?: mutableMapOf()).apply { put("indy", false) }
    }
}
graalvmNative.binaries.create("clientSmoke") {
    imageName.set("client-smoke")
    mainClass.set("example.smoke.ClientSmoke")
    classpath.setFrom(clientSmoke.runtimeClasspath)
    // The Gradle plugin of the native build tools takes the reachability metadata and the netty settings of the main and the test binaries
    // only, so a binary of its own sets the netty classes to initialize at run time, as Micronaut does for its layered images.
    buildArgs.addAll(listOf("io.netty.channel.unix.Errors", "io.netty.channel.unix.IovArray", "io.netty.channel.unix.Limits", "io.netty.buffer",
        "io.netty.channel", "io.netty.handler", "io.netty.resolver", "io.netty.util", "io.netty.bootstrap").map { "--initialize-at-run-time=$it" })
}

// Spock cannot run natively, so the native executable of the application is smoke-tested instead (#276): the script
// starts it, posts the queries of the Java and Kotlin smoke tests and asserts the response bodies, then runs the native
// executable of the client smoke test against it. Not part of `check`: a native build takes minutes and about 5 GB.
val nativeSmoke: Configuration by configurations.creating
dependencies {
    nativeSmoke("org.apache.groovy:groovy:${libs.versions.groovy.get()}")
    nativeSmoke("org.apache.groovy:groovy-json:${libs.versions.groovy.get()}")
}
tasks.register<JavaExec>("nativeSmokeTest") {
    description = "Builds the native executables, starts the application and asserts GraphQL responses, with the client smoke test (Groovy has no native test)."
    group = "verification"
    val executable = layout.buildDirectory.file("native/nativeCompile/${project.name}")
    val clientExecutable = layout.buildDirectory.file("native/nativeClientSmokeCompile/client-smoke")
    val script = layout.projectDirectory.file("src/nativeSmoke/groovy/NativeSmoke.groovy")
    dependsOn("nativeCompile", "nativeClientSmokeCompile")
    inputs.file(script)
    classpath = nativeSmoke
    mainClass.set("groovy.ui.GroovyMain")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(script.asFile.absolutePath, executable.get().asFile.absolutePath, clientExecutable.get().asFile.absolutePath)
    })
    outputs.upToDateWhen { false }
}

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

plugins {
    id("io.micronaut.build.internal.graphql-tools-test-module")
    id("me.champeau.jmh") version "0.7.4"
}

// The benchmarks of the GraphQL client (#684, #686): its codec, a blocking call of an embedded server and its cold start. They have a module
// of their own because they need the client, Micronaut Serialization, the Netty server and the HTTP client, and a benchmark jar that holds
// those beans starts and binds slower: test-suite-benchmarks measures the start-up of the server side against the reference commit, and
// its classpath must be the reference's (#1533).
dependencies {
    implementation(platform(libs.micronaut.platform))
    implementation(projects.micronautGraphqlToolsClient)
    implementation(mnSerde.micronaut.serde.jackson)
    // the loopback cases (#686) call an embedded server through the client and through a plain HTTP client
    implementation(mn.micronaut.http.server.netty)
    implementation(mn.micronaut.http.client)
    annotationProcessor(platform(libs.micronaut.platform))
    annotationProcessor(mnSerde.micronaut.serde.processor)
    implementation(mn.micronaut.inject)
    implementation(mn.micronaut.inject.java)
    annotationProcessor(mn.micronaut.inject.java)
    runtimeOnly(mnLogging.logback.classic)

    jmh(libs.jmh.core)
    jmh(platform(libs.micronaut.platform))
    jmhAnnotationProcessor(libs.jmh.generator.annprocess)
}

// The cold start of the client (#686): 10 clients of 20 operations each, declarative (@GraphQLClient) or plain (@Client with @Post), one
// mode per build, so that the JVM of a mode has the other one's bean definitions nowhere (-PcoldStartMode=declarative|plain; the default,
// none, generates no client and leaves the other cases as they were). scripts/client-coldstart-ab.py builds one jar per mode.
val coldStartMode = providers.gradleProperty("coldStartMode").getOrElse("none")
require(coldStartMode in listOf("none", "declarative", "plain")) { "-PcoldStartMode must be none, declarative or plain, not $coldStartMode" }
val coldStartClients = 10
val coldStartOperations = 20
val generatedColdStart = layout.buildDirectory.dir("generated/cold-start")

val generateColdStartClients = tasks.register("generateColdStartClients") {
    inputs.property("mode", coldStartMode)
    outputs.dir(generatedColdStart)
    doLast {
        val root = generatedColdStart.get().asFile
        root.deleteRecursively()
        val pkg = "io.micronaut.graphql.tools.benchmarks.coldstart"
        val javaDir = root.resolve("java/" + pkg.replace('.', '/')).also { it.mkdirs() }
        val count = if (coldStartMode == "none") 0 else coldStartClients
        for (c in 0 until count) {
            val operations = (0 until coldStartOperations).joinToString("\n\n") { o ->
                if (coldStartMode == "declarative") {
                    val document = "query Op${c}_$o(\$id: ID!) { book(id: \$id) { id title pages tags } }"
                    """
                    |    @GraphQLOperation("$document")
                    |    @GraphQLOperationMetadata(document = "$document", operationName = "Op${c}_$o", variables = "id", payload = "field")
                    |    ClientBook op$o(String id);
                    """.trimMargin()
                } else {
                    """
                    |    @Post("/graphql$o")
                    |    RawResponse op$o(@Body RawRequest request);
                    """.trimMargin()
                }
            }
            val header = if (coldStartMode == "declarative") {
                """
                |import io.micronaut.graphql.tools.benchmarks.codec.ClientCases.ClientBook;
                |import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
                |import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
                |import io.micronaut.graphql.tools.client.internal.GraphQLOperationMetadata;
                |
                |@GraphQLClient(id = ColdStartSuite.SERVICE, endpoint = "/coldstart/graphql")
                """.trimMargin()
            } else {
                """
                |import io.micronaut.graphql.tools.benchmarks.loopback.LoopbackModels.RawRequest;
                |import io.micronaut.graphql.tools.benchmarks.loopback.LoopbackModels.RawResponse;
                |import io.micronaut.http.annotation.Body;
                |import io.micronaut.http.annotation.Post;
                |import io.micronaut.http.client.annotation.Client;
                |
                |@Client(id = ColdStartSuite.SERVICE, path = "/coldstart")
                """.trimMargin()
            }
            javaDir.resolve("ColdClient$c.java").writeText(
                "package $pkg;\n\n$header\npublic interface ColdClient$c {\n\n$operations\n}\n")
        }
        val resolves = (0 until count).joinToString("\n") { "        context.getBean(ColdClient$it.class);" }
        javaDir.resolve("ColdStartSuite.java").writeText(
            """
            |package $pkg;
            |
            |import io.micronaut.context.BeanContext;
            |
            |/** Generated by generateColdStartClients: the mode of this build and its clients. */
            |public final class ColdStartSuite {
            |
            |    public static final String MODE = "$coldStartMode";
            |    public static final String SERVICE = "coldstart";
            |    public static final int CLIENTS = $count;
            |    public static final int OPERATIONS = ${if (count == 0) 0 else coldStartOperations};
            |
            |    private ColdStartSuite() {
            |    }
            |
            |    static int resolve(BeanContext context) {
$resolves
            |        return CLIENTS;
            |    }
            |}
            |""".trimMargin()
        )
    }
}


sourceSets.main {
    java.srcDir(files(generatedColdStart.map { it.dir("java") }).builtBy(generateColdStartClients))
}

// The native image of the cold-start entry point (#686): its size and its start time, per mode. Needs a GraalVM JDK (native-image) as the
// JDK of the build, and one mode per build: ./gradlew :test-suite-benchmarks-client:coldStartNativeImage -PcoldStartMode=plain|declarative.
// scripts/client-coldstart-native.py runs both and prints the sizes.
val nativeImage = File(System.getenv("JAVA_HOME") ?: System.getProperty("java.home"), "bin/native-image")
val coldStartNativeImage = tasks.register<Exec>("coldStartNativeImage") {
    group = "verification"
    description = "Builds a native image of the cold-start entry point of the selected -PcoldStartMode and prints its size."
    dependsOn(tasks.named("classes"))
    val binary = layout.buildDirectory.file("native/coldstart-$coldStartMode")
    outputs.file(binary)
    executable = nativeImage.path.toString()
    // Logback is left out: its logger is initialised at run time and an image without a binding logs through the no-op slf4j logger
    val imageClasspath = sourceSets.main.get().runtimeClasspath.filter { !it.name.startsWith("logback-") }
    // A change to ColdStartMain, the generated clients or a runtime dependency, or another mode, rebuilds the image
    inputs.files(imageClasspath).withPropertyName("imageClasspath").withNormalizer(ClasspathNormalizer::class.java)
    inputs.property("coldStartMode", coldStartMode)
    args("-cp", imageClasspath.asPath, "--no-fallback", "--initialize-at-run-time=io.netty.handler.pcap", "-o", binary.get().asFile.path,
        "io.micronaut.graphql.tools.benchmarks.coldstart.ColdStartMain")
    doFirst {
        require(coldStartMode != "none") { "coldStartNativeImage needs -PcoldStartMode=declarative or plain" }
        require(nativeImage.exists()) { "No native-image at $nativeImage: set JAVA_HOME to a GraalVM JDK" }
        binary.get().asFile.parentFile.mkdirs()
    }
    doLast { println("coldstart-$coldStartMode: ${binary.get().asFile.length()} bytes") }
}

val jmhSmokeTest by sourceSets.creating

configurations {
    named(jmhSmokeTest.implementationConfigurationName) { extendsFrom(configurations.implementation.get()) }
    named(jmhSmokeTest.runtimeOnlyConfigurationName) { extendsFrom(configurations.runtimeOnly.get()) }
}

dependencies {
    add(jmhSmokeTest.implementationConfigurationName, "org.junit.jupiter:junit-jupiter")
    add(jmhSmokeTest.implementationConfigurationName, sourceSets.main.get().output)
    add(jmhSmokeTest.runtimeOnlyConfigurationName, "org.junit.platform:junit-platform-launcher")
    add(jmhSmokeTest.implementationConfigurationName, libs.jmh.core)
    add(jmhSmokeTest.annotationProcessorConfigurationName, mn.micronaut.inject.java)
}

val jmhSmokeTestTask = tasks.register<Test>("jmhSmokeTest") {
    group = "verification"
    description = "Runs every JMH benchmark once in this JVM, so that they compile and run on every check."
    testClassesDirs = jmhSmokeTest.output.classesDirs
    classpath = jmhSmokeTest.runtimeClasspath + sourceSets["jmh"].output + sourceSets["jmh"].runtimeClasspath +
            files(tasks.named("jmhCompileGeneratedClasses"))
    // JMH locks jmh.lock in java.io.tmpdir, so builds on one machine collide there. The JVM gets a temp directory of
    // its own under this project's build directory, which only this build uses. The path is relative to the test's
    // working directory (this project), so it is the same on every machine.
    val jmhTempDir = layout.buildDirectory.dir("tmp/jmhSmokeTest")
    systemProperty("java.io.tmpdir", "build/tmp/jmhSmokeTest")
    doFirst { jmhTempDir.get().asFile.mkdirs() }
    useJUnitPlatform()
}

tasks.named("check") {
    dependsOn(jmhSmokeTestTask)
}

val quickProfile = providers.gradleProperty("jmh.profile").orNull == "quick"

jmh {
    jmhVersion = libs.versions.jmh
    fork = if (quickProfile) 1 else 2
    warmupIterations = if (quickProfile) 2 else 5
    iterations = if (quickProfile) 3 else 5
    warmup = "1s"
    timeOnIteration = "1s"
    profilers = listOf("gc")
    resultFormat = "JSON"
    // perf-nightly.yml reads this file: name it here, so that the format and the file name cannot drift apart.
    resultsFile = layout.buildDirectory.file("results/jmh/results.json")
    // The cold start is measured one fresh JVM per sample by scripts/client-coldstart-ab.py; the warm-up of this task would start contexts in the
    // same JVM first. The jar does the same by itself (BenchmarkJarMain, which jmhJar below makes the Main-Class).
    excludes = listOf("ClientColdStartBenchmark")
    includes = providers.gradleProperty("jmh.includes").map { listOf(it) }.orElse(listOf()).get()
}

// org.gradle.parallel is on, and two JMH runs at once disturb each other's numbers: the nightly workflow names both jmh tasks in one build
tasks.named("jmh") {
    mustRunAfter(":test-suite-benchmarks:jmh")
}

tasks.named<Jar>("jmhJar") {
    manifest {
        attributes["Main-Class"] = "io.micronaut.graphql.tools.benchmarks.BenchmarkJarMain"
    }
}

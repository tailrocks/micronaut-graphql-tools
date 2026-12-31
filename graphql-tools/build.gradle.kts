plugins {
    id("io.micronaut.build.internal.graphql-tools-module")
    id("io.micronaut.build.internal.graphql-tools-core-alignment")
    id("io.micronaut.build.internal.graphql-tools-core-lines")
}

dependencies {
    // The request body bean of the HTTP controller is @Serdeable, which makes it introspected at compile time (no reflection). Compile
    // time only: the library brings no JSON codec (BC-26), so neither dependency reaches the POM, and the application's mapper reads
    // the bean with its introspection (Serde) or its accessors (Jackson databind).
    compileOnly(mnSerde.micronaut.serde.api)
    annotationProcessor(mnSerde.micronaut.serde.processor)
    api(projects.micronautGraphqlToolsBinding)
    api(mnGraphql.micronaut.graphql)
    api(mnGraphql.graphql.java.extended.scalars)
    // Kotlin suspend resolvers (#185): the support bean is active only when these are on the classpath, so the library links no
    // Kotlin type otherwise. The versions are the ones that the Micronaut BOM manages.
    compileOnly(mn.kotlin.stdlib)
    compileOnly(mn.kotlinx.coroutines.core)
    // Kotlin Flow subscriptions (#181): the Flow adapter bean is active only when this is on the classpath too
    compileOnly(mn.kotlinx.coroutines.reactive)
    // The disconnect of an HTTP client cancels its execution (#429); the watcher bean is active only with the Netty server on the classpath
    compileOnly(mn.micronaut.http.server.netty)
    // The graphql-transport-ws and graphql-ws handlers are @ServerWebSocket beans (#1606). micronaut-graphql brings micronaut-websocket at its own older
    // core line, and the Micronaut platform BOM manages it behind the 5.3 HTTP server, which needs WebSocketMethods of 5.3. Declared here, the published
    // metadata requires the core floor, so Gradle resolves the module next to the server (Maven needs the declaration in the application, see the guide).
    implementation(mn.micronaut.websocket)
    // The graphql-binding management endpoint (#515): the endpoint bean is active only when Micronaut Management is on the classpath
    compileOnly(mn.micronaut.management)
    // ConstraintViolationException is mapped to errors when Micronaut Validation is on the application's classpath (#32)
    compileOnly(mnValidation.validation)

    testImplementation(mn.micronaut.inject.groovy)
    testRuntimeOnly(mn.snakeyaml)
    testImplementation(mn.micronaut.inject.java)
    testAnnotationProcessor(mn.micronaut.inject.java)
    // the visitor records the contracts that a type resolver bean inherits (#34), see below
    testAnnotationProcessor(projects.micronautGraphqlToolsProcessor)
    testImplementation(mnTest.micronaut.test.spock)
    testImplementation(libs.jetbrains.annotations)
    // ArchitectureRulesSpec: the reflection, Jackson and public-API rules read the bytecode of the library and of every published module that runs in an application.
    testImplementation(libs.archunit)
    // DocsCoverageSpec reads spring-configuration-metadata.json with groovy.json.JsonSlurper
    testImplementation(mn.groovy.json)
    testImplementation(mnLogging.logback.classic)
    testImplementation(libs.graphql.java.datetime)
    testImplementation(libs.graphql.java.extended.validation)
    // SerdeInputMutationSpec: an input class with Micronaut Serialization, and no Jackson databind on the test classpath (#36).
    testImplementation(mnSerde.micronaut.serde.api)
    testAnnotationProcessor(mnSerde.micronaut.serde.processor)
    // RequestExtensionsSpec calls the HTTP controller, which parses a JSON body with the JSON mapper of the application. Serde on jackson-core, no databind.
    testRuntimeOnly(mnSerde.micronaut.serde.jackson)
}

// The inherited-resolver specs need the contracts that the visitor of the processor writes into the annotation metadata of a bean
// class (the registry reads no class annotation by reflection, #34). The tests compile with the checks off: the specs bind resolvers
// that drift from every schema on purpose, and the visitor records the contracts either way. The processor is not a test
// dependency: ArchitectureRulesSpec reads the classes of the test runtime classpath, which must hold no compiler plug-in.
val visitor by configurations.creating {
    isCanBeConsumed = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
    }
}
dependencies {
    // the processor module declares micronaut-inject without a version and publishes no BOM (#1505), so this configuration brings the core BOM of the build
    visitor(platform(libs.micronaut.core))
    visitor(projects.micronautGraphqlToolsProcessor)
}
tasks.named<JavaCompile>("compileTestJava") {
    options.compilerArgs.add("-Amicronaut.graphql.tools.processor.checks=false")
}
// The Groovy compiler reads its options from system properties, so it runs in its own JVM (the default).
tasks.named<GroovyCompile>("compileTestGroovy") {
    classpath = classpath + visitor
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.checks=false")
}

// The floor of the line for the startup check of the graphql-java version (#1796): the version that -PgraphqlJavaLeg=floor tests, written from
// the version catalog into a constant of the main source set, so that the check cannot drift from what the build tests. A constant needs no
// resource lookup at startup and no native-image registration.
val generatedFloorDirectory = layout.buildDirectory.dir("generated/sources/graphqlJavaFloor/java")
val generateGraphQLJavaFloor = tasks.register("generateGraphQLJavaFloor") {
    val floor = libs.versions.floor.graphql.java.get()
    val directory = generatedFloorDirectory
    val header = rootProject.file("config/spotless.license.java")
    inputs.property("floor", floor)
    inputs.file(header)
    outputs.dir(directory)
    doLast {
        val file = directory.get().file("io/micronaut/graphql/tools/internal/checks/GraphQLJavaFloorVersion.java").asFile
        file.parentFile.mkdirs()
        file.writeText(
            header.readText().trimEnd() + "\n" +
                "package io.micronaut.graphql.tools.internal.checks;\n\n" +
                "/** Generated by the build from {@code floor-graphql-java} of {@code gradle/libs.versions.toml}: the oldest graphql-java that this line is tested with. */\n" +
                "final class GraphQLJavaFloorVersion {\n\n" +
                "    static final String VALUE = \"$floor\";\n\n" +
                "    private GraphQLJavaFloorVersion() {\n    }\n\n}\n"
        )
    }
}
sourceSets.main {
    java.srcDir(generateGraphQLJavaFloor.map { generatedFloorDirectory.get() })
}

// Warnings in the library's main code fail the build. Tests, the test-suite modules and the processor do not.
tasks.named<JavaCompile>("compileJava") {
    options.compilerArgs.add("-Werror")
}

// DocsCoverageSpec reads the README, the guide and the snippet sources next to this module behind Gradle's back, so
// they are declared as inputs: a documentation change must re-run the spec.
// The published modules are the modules of settings.gradle.kts except the test suites, the documentation examples and the BOM
// (the rule of .github/scripts/check-modules.py). DocsCoverageSpec and ArchitectureRulesSpec read their compiled output, so a new
// published module is covered without a change to the specs.
val publishedModulePaths = rootProject.subprojects.map { it.path }.filter { path ->
    val name = path.removePrefix(":").removePrefix("micronaut-")
    !name.startsWith("test-suite-") && !name.startsWith("docs-examples-") && name != "graphql-tools-bom"
}.sorted()

// These specs read the repository, the guide, the class files or the graphql-java jar as the `test` task describes them to them. Their
// verdict does not depend on the Micronaut core, so `testOnCoreFloor` and `testOnCoreLatest` (the core-lines plugin) leave them out.
listOf("testOnCoreFloor", "testOnCoreLatest").forEach { name ->
    tasks.named<Test>(name) {
        listOf("ArchitectureRules", "CheckstyleRules", "DocsCoverage", "ErrorReference", "GraphQLJavaFloorCheck", "GraphQLJavaVersion",
            "ModuleReadmes", "PackageDocumentation").forEach { exclude("**/${it}Spec*") }
    }
}

tasks.named<Test>("test") {
    val repositoryRoot = rootProject.layout.projectDirectory
    val guideInputProcessor = providers.gradleProperty("codegen.kotlin.processor").getOrElse("ksp")
    if (guideInputProcessor !in setOf("ksp", "kapt")) {
        throw GradleException("Unsupported -Pcodegen.kotlin.processor=$guideInputProcessor. Supported processors: ksp, kapt.")
    }
    systemProperty("docs.root", repositoryRoot.asFile.absolutePath)
    // GraphQLJavaVersionSpec reads the real graphql-java jar and compares the result with what the leg and the floor of the catalog say.
    systemProperty("graphql.java.leg", providers.gradleProperty("graphqlJavaLeg").getOrElse("default"))
    systemProperty("graphql.java.floor", libs.versions.floor.graphql.java.get())
    systemProperty("guide-input-source", "../build-guide-inputs/$guideInputProcessor")
    dependsOn(
        ":test-suite-codegen-java:generateGuideInputs",
        ":test-suite-codegen-kotlin:generateGuideInputs",
        ":test-suite-codegen-groovy:generateGuideInputs",
    )
    inputs.files(
        rootProject.project(":test-suite-codegen-java").layout.projectDirectory.dir("build-guide-inputs/$guideInputProcessor/java"),
        rootProject.project(":test-suite-codegen-kotlin").layout.projectDirectory.dir("build-guide-inputs/$guideInputProcessor/kotlin"),
        rootProject.project(":test-suite-codegen-groovy").layout.projectDirectory.dir("build-guide-inputs/$guideInputProcessor/groovy"),
    ).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("codegenGuideGeneratedSources")
    val publishedOutputs = publishedModulePaths.flatMap { path ->
        listOf("java", "kotlin", "groovy").map { language -> project(path).layout.buildDirectory.dir("classes/$language/main") }
    }
    publishedModulePaths.forEach { path -> dependsOn("$path:classes") }
    inputs.files(publishedOutputs).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("publishedModuleClasses")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dpublished.modules.classes=" + publishedOutputs.filter { it.get().asFile.isDirectory }.joinToString(File.pathSeparator) { it.get().asFile.absolutePath })
    })
    inputs.files(repositoryRoot.file("README.md"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("docsReadme")
    // ModuleReadmesSpec compares the module map with settings.gradle.kts and reads each module's README.
    inputs.files(repositoryRoot.file("settings.gradle.kts"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("settingsFile")
    inputs.files(repositoryRoot.asFileTree.matching { include("*/README.md") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("moduleReadmes")
    // PackageDocumentationSpec lists the Java packages of the library modules and compares them with the API map.
    inputs.files(repositoryRoot.asFileTree.matching { include("graphql-tools*/src/main/java/**") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("moduleSources")
    inputs.files(repositoryRoot.asFileTree.matching { include("src/main/docs/guide/**", "test-suite-*/src/main/**", "test-suite-*/src/test/**") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("docsSources")
}

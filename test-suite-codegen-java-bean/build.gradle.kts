import io.micronaut.graphql.tools.codegen.GenerateServerCode

plugins {
    id("io.micronaut.build.internal.graphql-tools-license")
    id("io.micronaut.application")
}

repositories {
    mavenCentral()
}

// One schema for every language suite (#188); the suites differ only in the language, the model style and the generator options.
val sharedSchemaRoot = rootProject.layout.projectDirectory.dir("config/codegen-suites/resources")
val sharedSchema = sharedSchemaRoot.dir("graphql")

// The proof that generated code binds with no hand-written glue (#213): the sources of the application's contracts and models are the
// output of the code generator, written by an internal build task (the way the generator test suites of Micronaut run their generators,
// not the published plugin) and compiled with this module. Same schema as test-suite-codegen-java, with modelStyle BEAN (the models are mutable beans), rootContracts PER_TYPE and typeContracts PER_FIELD (the other grouping of the contracts). The resolvers in `example` only implement the generated contracts.
dependencies {
    implementation(projects.micronautGraphqlTools)
    implementation(projects.micronautGraphqlToolsScalars)
    implementation(mn.reactor)
    runtimeOnly(mn.micronaut.jackson.databind)
    annotationProcessor(projects.micronautGraphqlToolsProcessor)
    testImplementation(projects.micronautGraphqlToolsCodegen)
    runtimeOnly(mnLogging.logback.classic)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("example.Application")
}

java {
    sourceCompatibility = JavaVersion.toVersion("21")
    targetCompatibility = JavaVersion.toVersion("21")
}

graalvmNative.toolchainDetection = false
graalvmNative.binaries.configureEach { buildArgs.add("-H:+SharedArenaSupport") }

micronaut {
    version.set(libs.versions.micronaut.platform)
    runtime("netty")
    testRuntime("junit5")
    processing {
        incremental(true)
        annotations("example.*")
    }
}

val serverCodegen: Configuration = configurations.create("serverCodegen") {
    isCanBeConsumed = false
    isCanBeResolved = true
}
dependencies {
    serverCodegen(projects.micronautGraphqlToolsCodegen)
}

val generateServerCode = tasks.register<GenerateServerCode>("generateServerCode") {
    description = "Generates the contracts and models of the application from its schema."
    schemaDirectory.set(sharedSchema)
    generatorOptions.set(listOf(
        "packageName=example.generated", "modelStyle=BEAN", "rootContracts=PER_TYPE", "typeContracts=PER_FIELD",
        "interfaceTypes.size=1", "interfaceTypes.0=@open",
        "inputOmission=ARGUMENT_VALUE",
        "resolverFields.size=1", "resolverFields.0=Book.summary",
        "identifierMappings.Query.class=classValue"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.main {
    java.srcDir(generateServerCode.flatMap { it.sourcesDirectory })
    resources.srcDir(generateServerCode.flatMap { it.resourcesDirectory })
    resources.srcDir(sharedSchemaRoot)
}

abstract class GraphQLSchemaDirs : CommandLineArgumentProvider {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dirs: ConfigurableFileCollection

    @get:Internal
    abstract val moduleDir: DirectoryProperty

    override fun asArguments() = listOf(
        "-Amicronaut.graphql.tools.processor.schema.dirs=" + dirs.files.joinToString(File.pathSeparator) { it.absolutePath },
        "-Amicronaut.graphql.tools.processor.module.dir=" + moduleDir.get().asFile.absolutePath)
}

tasks.named<JavaCompile>("compileJava") {
    options.compilerArgumentProviders.add(objects.newInstance<GraphQLSchemaDirs>().apply {
        dirs.from(files(sharedSchema))
        moduleDir.set(layout.projectDirectory)
    })
}

// -Pmanifest.update rewrites the golden binding manifest (GeneratedManifestTest)
tasks.named<Test>("test") {
    providers.gradleProperty("manifest.update").orNull?.let {
        systemProperty("manifest.update", layout.projectDirectory.dir("src/test/resources/manifest").asFile.absolutePath)
    }
}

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
val guideInputProcessor = providers.gradleProperty("codegen.kotlin.processor").getOrElse("ksp")
if (guideInputProcessor !in setOf("ksp", "kapt")) {
    throw GradleException("Unsupported -Pcodegen.kotlin.processor=$guideInputProcessor. Supported processors: ksp, kapt.")
}
val guideInputOutput = layout.projectDirectory.dir("build-guide-inputs/$guideInputProcessor")

// The proof that generated code binds with no hand-written glue (#213): the sources of the application's contracts and models are the
// output of the code generator, written by an internal build task (the way the generator test suites of Micronaut run their generators,
// not the published plugin) and compiled with this module. The resolvers in `example` only implement the generated contracts.
dependencies {
    implementation(projects.micronautGraphqlTools)
    implementation(projects.micronautGraphqlToolsScalars)
    implementation(mn.reactor)
    implementation(mnSecurity.micronaut.security.annotations)
    runtimeOnly(mn.micronaut.jackson.databind)
    annotationProcessor(projects.micronautGraphqlToolsProcessor)
    testAnnotationProcessor(projects.micronautGraphqlToolsProcessor)
    testImplementation(projects.micronautGraphqlToolsCodegen)
    testImplementation(mnSecurity.micronaut.security)
    // Test scope: the request test of the type-guard models runs the security module over them.
    testImplementation(projects.micronautGraphqlToolsSecurity)
    runtimeOnly(mnLogging.logback.classic)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("example.Application")
}

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

graalvmNative.toolchainDetection = false
graalvmNative.binaries.configureEach { buildArgs.add("-H:+SharedArenaSupport") }

// Micronaut Security (test-only here) keeps AuthenticationMode constants in condition annotation metadata.
graalvmNative.binaries.configureEach { buildArgs.add("--initialize-at-build-time=io.micronaut.security.authentication.AuthenticationMode") }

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
        "packageName=example.generated",
        "interfaceTypes.size=1", "interfaceTypes.0=@open",
        "generateBindingIndex=true",
        "inputOmission=ARGUMENT_VALUE",
        "resolverFields.size=1", "resolverFields.0=Book.summary",
        "identifierMappings.Query.class=classValue"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/resources"))
    doFirst { cleanOutputs() }
}
// The guards of an interface field on the models that implement it: the annotation is mapped from a directive, as a security setup does.
val generateGuardedModels = tasks.register<GenerateServerCode>("generateGuardedModels") {
    description = "Generates models whose interface fields carry a mapped directive annotation."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/java-guards"))
    generatorOptions.set(listOf(
        "packageName=example.guarded",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")",
        "directiveAnnotations.auditor=io.micronaut.security.annotation.Secured(\"AUDITOR\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/guardedModels/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/guardedModels/resources"))
    doFirst { cleanOutputs() }
}

val generateGuideInputs = tasks.register<GenerateServerCode>("generateGuideInputs") {
    description = "Generates the input examples shown in the guide."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/guide-inputs"))
    generatorOptions.set(listOf(
        "packageName=example.guide.inputs",
        "inputOmission=ARGUMENT_VALUE",
        "omissionFields.size=2", "omissionFields.0=ContactPatch.*", "omissionFields.1=Address.city"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(guideInputOutput.dir("java"))
    resourcesDirectory.set(guideInputOutput.dir("resources"))
    doFirst { cleanOutputs() }
    doLast {
        listOf("Contact", "ContactPatch").forEach { name ->
            val source = sourcesDirectory.get().file("example/guide/inputs/model/$name.java").asFile
            val generated = source.readText()
            if (!generated.contains("// tag::input[]")) {
                source.writeText("// tag::input[]\n$generated\n// end::input[]\n")
            }
        }
    }
}
// The models that implement a JDK interface and a marker interface of this module (the option modelInterfaces); they are test sources, as the marker is.
val generateModelInterfaces = tasks.register<GenerateServerCode>("generateModelInterfaces") {
    description = "Generates models that implement the interfaces of the option modelInterfaces."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/model-interfaces"))
    generatorOptions.set(listOf(
        "packageName=example.modelinterfaces",
        "modelInterfaces.size=2", "modelInterfaces.0=java.io.Serializable", "modelInterfaces.1=example.modelinterfaces.ModelMarker"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/modelInterfaces/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/modelInterfaces/resources"))
    doFirst { cleanOutputs() }
}
// An open interface whose generated name carries a type-name suffix: its @GraphQLType keeps the schema name.
val generateTypeNameSuffix = tasks.register<GenerateServerCode>("generateTypeNameSuffix") {
    description = "Generates an open interface whose generated name carries a type-name suffix."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-name-suffix"))
    generatorOptions.set(listOf(
        "packageName=example.typenamesuffix",
        "typeNameSuffix=Dto",
        "interfaceTypes.size=1", "interfaceTypes.0=@open"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeNameSuffix/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeNameSuffix/resources"))
    doFirst { cleanOutputs() }
}
// A guard directive on an object type, mapped to the Secured annotation: the models of the type-guard test (#1218); the annotation is on the generated class only.
val generateTypeGuards = tasks.register<GenerateServerCode>("generateTypeGuards") {
    description = "Generates the models whose object type carries a mapped guard directive."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards/generator"))
    generatorOptions.set(listOf(
        "packageName=example.typeguard",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/resources"))
    doFirst { cleanOutputs() }
}
// Two object types that both have a field named `type` with the default nameConstants = FIELDS (#1282): generation must not report a name collision.
val generateTypeField = tasks.register<GenerateServerCode>("generateTypeField") {
    description = "Generates the name constants of two types that both have a field named type."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-field"))
    generatorOptions.set(listOf(
        "packageName=example.typefield",
        "nameConstants=FIELDS"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeField/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeField/resources"))
    doFirst { cleanOutputs() }
}
// A DataLoader parameter in a generated resolver contract (#1300): the contract of Volume.writer takes the loader of the writers.
val generateDataLoaderParameters = tasks.register<GenerateServerCode>("generateDataLoaderParameters") {
    description = "Generates a resolver contract whose method takes a DataLoader parameter."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/data-loader-parameters/generator"))
    generatorOptions.set(listOf(
        "packageName=example.dataloaderparameters",
        "resolverFields.size=1", "resolverFields.0=Volume.writer", "resolverReturnType=COMPLETION_STAGE",
        "dataLoaderParameters.Volume.writer=writerLoader<Integer, Writer>"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/dataLoaderParameters/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/dataLoaderParameters/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.test {
    java.srcDir(generateTypeField.flatMap { it.sourcesDirectory })
    java.srcDir(generateGuardedModels.flatMap { it.sourcesDirectory })
    java.srcDir(generateModelInterfaces.flatMap { it.sourcesDirectory })
    java.srcDir(generateTypeNameSuffix.flatMap { it.sourcesDirectory })
    java.srcDir(generateTypeGuards.flatMap { it.sourcesDirectory })
    java.srcDir(generateDataLoaderParameters.flatMap { it.sourcesDirectory })
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards"))
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/data-loader-parameters"))
}
tasks.named<Delete>("clean") {
    delete(guideInputOutput)
}
// The guards of an interface field on the Java classes that implement it: the annotation is mapped from a directive, as a security setup does.
val generateInterfaceGuards = tasks.register<GenerateServerCode>("generateInterfaceGuards") {
    description = "Generates the Java models whose interface fields carry a mapped directive annotation."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/interface-guards"))
    generatorOptions.set(listOf(
        "packageName=example.guards",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")",
        "directiveAnnotations.staff=io.micronaut.security.annotation.Secured(\"STAFF\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/interfaceGuards/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/interfaceGuards/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.main {
    java.srcDir(generateServerCode.flatMap { it.sourcesDirectory })
    java.srcDir(generateInterfaceGuards.flatMap { it.sourcesDirectory })
    java.srcDir(generateGuideInputs.flatMap { it.sourcesDirectory })
    resources.srcDir(generateServerCode.flatMap { it.resourcesDirectory })
    resources.srcDir(sharedSchemaRoot)
}

// Open interfaces with field names whose accessor Micronaut introspects under another name (iOSVersion, aB, Upper): an application binds them.
val generateAccessorNames = tasks.register<GenerateServerCode>("generateAccessorNames") {
    description = "Generates the open interfaces and models with unusual accessor names."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names/accessor-names-types"))
    generatorOptions.set(listOf(
        "packageName=example.accessornames",
        "interfaceTypes.size=1", "interfaceTypes.0=@asInterface",
        "identifierMappings.AccessorDevice.iPadVersion=ipadVersion",
        "identifierMappings.AccessorKeyword.case=caseValue",
        "identifierMappings.AccessorKeyword.default=defaultValues",
        "identifierMappings.AccessorKeyword.new=newEntries"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/accessorNames/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/accessorNames/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.test {
    java.srcDir(generateAccessorNames.flatMap { it.sourcesDirectory })
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names"))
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

tasks.named<JavaCompile>("compileTestJava") {
    options.compilerArgumentProviders.add(objects.newInstance<GraphQLSchemaDirs>().apply {
        dirs.from(files(sharedSchema, rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards/generator"), rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards/query"), rootProject.layout.projectDirectory.dir("config/codegen-suites/data-loader-parameters/generator"), rootProject.layout.projectDirectory.dir("config/codegen-suites/data-loader-parameters/query"), rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names/accessor-names-types"), rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names/accessor-names-query")))
        moduleDir.set(layout.projectDirectory)
    })
}

// -Pmanifest.update rewrites the golden binding manifest (GeneratedManifestTest)
tasks.named<Test>("test") {
    providers.gradleProperty("manifest.update").orNull?.let {
        systemProperty("manifest.update", layout.projectDirectory.dir("src/test/resources/manifest").asFile.absolutePath)
    }
}

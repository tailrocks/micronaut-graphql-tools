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
    implementation(mnSecurity.micronaut.security.annotations)
    runtimeOnly(mn.micronaut.jackson.databind)
    annotationProcessor(projects.micronautGraphqlToolsProcessor)
    testImplementation(projects.micronautGraphqlToolsCodegen)
    testImplementation(mnSecurity.micronaut.security)
    // Test scope: the request tests of the protected capitalized fields run the security module over the generated probe models.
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
// Micronaut Security (test-only here) keeps AuthenticationMode constants in condition annotation metadata; the graphql-tools-security module ships this flag, which this suite does not depend on.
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
        "packageName=example.generated", "modelStyle=BEAN", "rootContracts=PER_TYPE", "typeContracts=PER_FIELD",
        // the three lines that make the generated beans mutable with constructors: bean models, an all-args constructor, bean inputs
        "beanConstructor=ALL_ARGS", "inputStyle=BEAN",
        "interfaceTypes.size=1", "interfaceTypes.0=@open",
        "inputOmission=ARGUMENT_VALUE",
        "resolverFields.size=1", "resolverFields.0=Book.summary",
        "identifierMappings.Query.class=classValue",
        // an input field whose Java name differs from its SDL name: the query variable still uses the SDL name `minYear`
        "identifierMappings.BookFilter.minYear=fromYear"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/resources"))
    doFirst { cleanOutputs() }
}
// The guards of an interface field on the Java classes that implement it: the annotation is mapped from a directive, as a security setup does.
val generateInterfaceGuards = tasks.register<GenerateServerCode>("generateInterfaceGuards") {
    description = "Generates the Java models whose interface fields carry a mapped directive annotation."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/interface-guards"))
    generatorOptions.set(listOf(
        "modelStyle=BEAN",
        "packageName=example.guards",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")",
        "directiveAnnotations.staff=io.micronaut.security.annotation.Secured(\"STAFF\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/interfaceGuards/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/interfaceGuards/resources"))
    doFirst { cleanOutputs() }
}

// The test-only model exercises bean property names through Micronaut's generated BeanIntrospection.
val generateCapitalizedBean = tasks.register<GenerateServerCode>("generateCapitalizedBean") {
    description = "Generates a focused bean model for property-name introspection tests."
    schemaDirectory.set(layout.projectDirectory.dir("src/test/schema/capitalized-bean"))
    generatorOptions.set(listOf(
        "packageName=example.generated.probe", "modelStyle=BEAN", "inputStyle=BEAN",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/testServerCode/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/testServerCode/resources"))
    doFirst { cleanOutputs() }
}

// The guards of an interface field on the models that implement it: the annotation is mapped from a directive, as a security setup does.
val generateGuardedModels = tasks.register<GenerateServerCode>("generateGuardedModels") {
    description = "Generates models whose interface fields carry a mapped directive annotation."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/java-guards"))
    generatorOptions.set(listOf(
        "packageName=example.guarded", "modelStyle=BEAN",
        // bean inputs: the guard of an input field must stay visible on the introspected property, as it does on a bean model
        "beanConstructor=ALL_ARGS", "inputStyle=BEAN",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")",
        "directiveAnnotations.auditor=io.micronaut.security.annotation.Secured(\"AUDITOR\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/guardedModels/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/guardedModels/resources"))
    doFirst { cleanOutputs() }
}
// Models whose names carry a type-name suffix and that the generator writes as open interfaces: hand-written classes implement them, and no dictionary names them.
val generateRenamedModels = tasks.register<GenerateServerCode>("generateRenamedModels") {
    description = "Generates the renamed open-interface models that hand-written classes implement."
    schemaDirectory.set(layout.projectDirectory.dir("src/test/schema/renamed-models"))
    generatorOptions.set(listOf(
        "packageName=example.generated.renamed", "modelStyle=BEAN", "beanConstructor=ALL_ARGS", "typeNameSuffix=Graph",
        "sealedAbstractTypes=NEVER",
        "interfaceTypes.size=1", "interfaceTypes.0=@asInterface"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/renamedModels/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/renamedModels/resources"))
    doFirst { cleanOutputs() }
}
// An open interface with fluent accessors next to bean models: modelStyle stays BEAN, so the models are mutable beans, and interfaceAccessors FLUENT
// gives the interface of the selected type `id()` and @AccessorsStyle(readPrefixes = ""), so that a hand-written record implements it.
val generateFluentInterfaces = tasks.register<GenerateServerCode>("generateFluentInterfaces") {
    description = "Generates the open interface with fluent accessors that a hand-written record implements, and its bean models."
    schemaDirectory.set(layout.projectDirectory.dir("src/test/schema/fluent-interfaces"))
    generatorOptions.set(listOf(
        "packageName=example.generated.fluent", "modelStyle=BEAN", "beanConstructor=ALL_ARGS",
        "interfaceAccessors=FLUENT",
        "interfaceTypes.size=1", "interfaceTypes.0=@asFluentInterface"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/fluentInterfaces/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/fluentInterfaces/resources"))
    doFirst { cleanOutputs() }
}
// The same open interface with bean accessors next to record models: modelStyle RECORD declares id() on the models, and interfaceAccessors BEAN
// gives the interface of the selected type `getId()` (and `getActive()` for a boolean), so that a hand-written class with getters implements it.
val generateBeanInterfaces = tasks.register<GenerateServerCode>("generateBeanInterfaces") {
    description = "Generates the open interface with bean accessors that a hand-written class implements, and its record models."
    schemaDirectory.set(layout.projectDirectory.dir("src/test/schema/bean-interfaces"))
    generatorOptions.set(listOf(
        "packageName=example.generated.beaninterfaces", "modelStyle=RECORD",
        "interfaceAccessors=BEAN",
        "interfaceTypes.size=1", "interfaceTypes.0=@asBeanInterface"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/beanInterfaces/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/beanInterfaces/resources"))
    doFirst { cleanOutputs() }
}
// A guard directive on an object type, mapped to the Secured annotation: the models of the type-guard test (#1218); the annotation is on the generated class only.
val generateTypeGuards = tasks.register<GenerateServerCode>("generateTypeGuards") {
    description = "Generates the models whose object type carries a mapped guard directive."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards/generator"))
    generatorOptions.set(listOf(
        "modelStyle=BEAN",
        "packageName=example.typeguard",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/java"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.main {
    java.srcDir(generateServerCode.flatMap { it.sourcesDirectory })
    java.srcDir(generateInterfaceGuards.flatMap { it.sourcesDirectory })
    resources.srcDir(generateServerCode.flatMap { it.resourcesDirectory })
    resources.srcDir(sharedSchemaRoot)
}
sourceSets.test {
    java.srcDir(generateCapitalizedBean.flatMap { it.sourcesDirectory })
    java.srcDir(generateRenamedModels.flatMap { it.sourcesDirectory })
    java.srcDir(generateFluentInterfaces.flatMap { it.sourcesDirectory })
    java.srcDir(generateBeanInterfaces.flatMap { it.sourcesDirectory })
    resources.srcDir(layout.projectDirectory.dir("src/test/schema"))
    java.srcDir(generateGuardedModels.flatMap { it.sourcesDirectory })
    java.srcDir(generateTypeGuards.flatMap { it.sourcesDirectory })
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards"))
}

// Open interfaces with field names whose accessor Micronaut introspects under another name (iOSVersion, aB, Upper): an application binds them.
val generateAccessorNames = tasks.register<GenerateServerCode>("generateAccessorNames") {
    description = "Generates the open interfaces and models with unusual accessor names."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names/accessor-names-types"))
    generatorOptions.set(listOf(
        "modelStyle=BEAN", "packageName=example.accessornames",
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

// -Pmanifest.update rewrites the golden binding manifest (GeneratedManifestTest)
tasks.named<Test>("test") {
    providers.gradleProperty("manifest.update").orNull?.let {
        systemProperty("manifest.update", layout.projectDirectory.dir("src/test/resources/manifest").asFile.absolutePath)
    }
}

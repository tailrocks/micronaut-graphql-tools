import com.google.devtools.ksp.gradle.KspExtension
import io.micronaut.graphql.tools.codegen.GenerateServerCode
import org.jetbrains.kotlin.gradle.plugin.KaptExtension

plugins {
    id("io.micronaut.build.internal.graphql-tools-license")
    id("io.micronaut.application")
    id("org.jetbrains.kotlin.jvm")
}

val processor = providers.gradleProperty("codegen.kotlin.processor").getOrElse("ksp")
when (processor) {
    "ksp" -> pluginManager.apply("com.google.devtools.ksp")
    "kapt" -> {
        layout.buildDirectory.set(layout.projectDirectory.dir("build/kapt"))
        pluginManager.apply("org.jetbrains.kotlin.kapt")
    }
    else -> throw GradleException("Unsupported -Pcodegen.kotlin.processor=$processor. Supported processors: ksp, kapt.")
}
val otherProcessorPlugin = if (processor == "ksp") "org.jetbrains.kotlin.kapt" else "com.google.devtools.ksp"
pluginManager.withPlugin(otherProcessorPlugin) {
    throw GradleException("Unexpected plugin $otherProcessorPlugin for -Pcodegen.kotlin.processor=$processor.")
}

repositories {
    mavenCentral()
}

// One schema for every language suite (#188); the suites differ only in the language, the model style and the generator options.
val sharedSchemaRoot = rootProject.layout.projectDirectory.dir("config/codegen-suites/resources")
val sharedSchema = sharedSchemaRoot.dir("graphql")
val guardSchemaRoot = rootProject.layout.projectDirectory.dir("config/codegen-suites/guard-contracts")
val guardOutput = layout.projectDirectory.dir("build-guide-inputs/$processor/guard")
val guideInputOutput = layout.projectDirectory.dir("build-guide-inputs/$processor")

// The Kotlin counterpart of test-suite-codegen-java (#187): the sources of the application's contracts and models are the Kotlin output of
// the code generator, written by an internal build task and compiled with this module by Kotlin. The selected processor runs Micronaut
// and the compile-time checks over them like over any source. The resolvers in `example` only implement the generated contracts.
dependencies {
    implementation(projects.micronautGraphqlTools)
    implementation(projects.micronautGraphqlToolsScalars)
    implementation(mn.reactor)
    implementation(mnSecurity.micronaut.security.annotations)
    implementation(mnKotlin.micronaut.kotlin.runtime)
    implementation(mn.kotlin.stdlib)
    implementation(mn.kotlinx.coroutines.core)
    implementation(mn.kotlinx.coroutines.reactive)
    runtimeOnly(mn.micronaut.jackson.databind)
    add(processor, if (processor == "ksp") mn.micronaut.inject.kotlin else mn.micronaut.inject.java)
    add(processor, projects.micronautGraphqlToolsProcessor)
    implementation(mnValidation.micronaut.validation)
    add(processor, mnValidation.micronaut.validation.processor)
    testImplementation(projects.micronautGraphqlToolsCodegen)
    implementation(projects.micronautGraphqlToolsSecurity)
    implementation(mnSecurity.micronaut.security)
    runtimeOnly(mnLogging.logback.classic)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("example.ApplicationKt")
}

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

// The runtime library follows the Kotlin compiler plugin, as in test-suite-kotlin.
configurations.matching { !it.name.startsWith(processor) }.configureEach {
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
    description = "Generates the Kotlin contracts and models of the application from its schema."
    schemaDirectory.set(sharedSchema)
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "kotlinSuspend=true",
        "subscriptionReturnType=kotlinx.coroutines.flow.Flow",
        "packageName=example.generated",
        "interfaceTypes.size=1", "interfaceTypes.0=@open",
        "inputOmission=ARGUMENT_VALUE",
        "resolverFields.size=1", "resolverFields.0=Book.summary",
        "identifierMappings.Query.class=classValue"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/kotlin"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/resources"))
    doFirst { cleanOutputs() }
}
// The contract of a secured root field, whose Secured annotation the generator writes from a directive; the security module reads it from the
// suspend method that implements the contract (#1219).
val generateGuardContracts = tasks.register<GenerateServerCode>("generateGuardContracts") {
    description = "Generates the contract of a secured root field from its directive."
    schemaDirectory.set(guardSchemaRoot.dir("generator"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "kotlinSuspend=true",
        "packageName=example.guard",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(guardOutput.dir("kotlin"))
    resourcesDirectory.set(guardOutput.dir("resources"))
    doFirst { cleanOutputs() }
}
val generateGuideInputs = tasks.register<GenerateServerCode>("generateGuideInputs") {
    description = "Generates the input examples shown in the guide."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/guide-inputs"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.guide.inputs",
        "inputOmission=ARGUMENT_VALUE",
        "omissionFields.size=2", "omissionFields.0=ContactPatch.*", "omissionFields.1=Address.city"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(guideInputOutput.dir("kotlin"))
    resourcesDirectory.set(guideInputOutput.dir("resources"))
    doFirst { cleanOutputs() }
    doLast {
        listOf("Contact", "ContactPatch").forEach { name ->
            val source = sourcesDirectory.get().file("example/guide/inputs/model/$name.kt").asFile
            val generated = source.readText()
            if (!generated.contains("// tag::input[]")) {
                source.writeText("// tag::input[]\n$generated\n// end::input[]\n")
            }
        }
    }
}
val guardedOutput = layout.buildDirectory.dir("guarded-inputs")
val generateGuardedCode = tasks.register<GenerateServerCode>("generateGuardedCode") {
    description = "Generates models whose interface fields carry a mapped security annotation."
    schemaDirectory.set(layout.projectDirectory.dir("guarded/graphql"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.guarded",
        "interfaceTypes.size=1", "interfaceTypes.0=@open",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")",
        "directiveAnnotations.auditor=io.micronaut.security.annotation.Secured(\"AUDITOR\")",
        "directiveAnnotations.notBlank=jakarta.validation.constraints.NotBlank",
        "directiveAnnotations.size=jakarta.validation.constraints.Size(min = {{min}}, max = {{max}})"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(guardedOutput.map { it.dir("kotlin") })
    resourcesDirectory.set(guardedOutput.map { it.dir("resources") })
    doFirst { cleanOutputs() }
}
val guardedPlainOutput = layout.buildDirectory.dir("guarded-plain-inputs")
val generateGuardedPlainCode = tasks.register<GenerateServerCode>("generateGuardedPlainCode") {
    description = "Generates interfaces that stay plain and carry a re-declared guard, which a hand-written class can implement."
    schemaDirectory.set(layout.projectDirectory.dir("guarded-plain/graphql"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.guardedplain",
        "sealedAbstractTypes=NEVER",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")",
        "directiveAnnotations.auditor=io.micronaut.security.annotation.Secured(\"AUDITOR\")",
        "directiveAnnotations.label=io.micronaut.http.annotation.Header(name = \"X-{{n}}\", value = \"v\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(guardedPlainOutput.map { it.dir("kotlin") })
    resourcesDirectory.set(guardedPlainOutput.map { it.dir("resources") })
    doFirst { cleanOutputs() }
}
// The models that implement a JDK interface and a marker interface of this module (the option modelInterfaces); they are test sources, as the marker is.
val modelInterfacesOutput = layout.buildDirectory.dir("model-interfaces")
val generateModelInterfaces = tasks.register<GenerateServerCode>("generateModelInterfaces") {
    description = "Generates models that implement the interfaces of the option modelInterfaces."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/model-interfaces"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.modelinterfaces",
        "modelInterfaces.size=2", "modelInterfaces.0=java.io.Serializable", "modelInterfaces.1=example.modelinterfaces.ModelMarker"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(modelInterfacesOutput.map { it.dir("kotlin") })
    resourcesDirectory.set(modelInterfacesOutput.map { it.dir("resources") })
    doFirst { cleanOutputs() }
}
// The open interface of a type whose generated name carries a type-name suffix; its SDL name is the name without the suffix (#1084).
val typeNameSuffixOutput = layout.buildDirectory.dir("type-name-suffix")
val generateTypeNameSuffix = tasks.register<GenerateServerCode>("generateTypeNameSuffix") {
    description = "Generates an open interface whose generated name carries a type-name suffix."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-name-suffix"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.typenamesuffix",
        "typeNameSuffix=Dto",
        "interfaceTypes.size=1", "interfaceTypes.0=@open"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(typeNameSuffixOutput.map { it.dir("kotlin") })
    resourcesDirectory.set(typeNameSuffixOutput.map { it.dir("resources") })
    doFirst { cleanOutputs() }
}
// A guard directive on an object type, mapped to the Secured annotation: the models of the type-guard test (#1218); the annotation is on the generated class only.
val generateTypeGuards = tasks.register<GenerateServerCode>("generateTypeGuards") {
    description = "Generates the models whose object type carries a mapped guard directive."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards/generator"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.typeguard",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/kotlin"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/resources"))
    doFirst { cleanOutputs() }
}
// The guide inputs again with inputStyle BEAN (data classes with var properties); test sources, in a package of their own.
val inputBeansOutput = layout.buildDirectory.dir("input-beans")
val generateInputBeans = tasks.register<GenerateServerCode>("generateInputBeans") {
    description = "Generates the guide inputs as beans (data classes with var properties) for the option inputStyle."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/guide-inputs"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.inputbeans",
        "inputStyle=BEAN",
        "inputOmission=ARGUMENT_VALUE",
        "omissionFields.size=2", "omissionFields.0=ContactPatch.*", "omissionFields.1=Address.city"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(inputBeansOutput.map { it.dir("kotlin") })
    resourcesDirectory.set(inputBeansOutput.map { it.dir("resources") })
    doFirst { cleanOutputs() }
}
// A bean model with an all-args constructor (the options modelStyle BEAN and beanConstructor ALL_ARGS); test sources, in a package of their own (#1406).
val beanConstructorOutput = layout.buildDirectory.dir("bean-constructor")
val generateBeanConstructor = tasks.register<GenerateServerCode>("generateBeanConstructor") {
    description = "Generates a bean model with a no-argument and an all-args constructor."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/bean-constructor"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.beanconstructor",
        "modelStyle=BEAN",
        "beanConstructor=ALL_ARGS"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(beanConstructorOutput.map { it.dir("kotlin") })
    resourcesDirectory.set(beanConstructorOutput.map { it.dir("resources") })
    doFirst { cleanOutputs() }
}
// Open interfaces with field names whose accessor Micronaut introspects under another name (iOSVersion, aB, Upper): an application binds them.
val generateAccessorNames = tasks.register<GenerateServerCode>("generateAccessorNames") {
    description = "Generates the open interfaces and models with unusual accessor names."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names/accessor-names-types"))
    generatorOptions.set(listOf(
        "language=KOTLIN", "packageName=example.accessornames",
        "interfaceTypes.size=1", "interfaceTypes.0=@asInterface",
        "identifierMappings.AccessorDevice.iPadVersion=ipadVersion",
        "identifierMappings.AccessorKeyword.case=caseValue",
        "identifierMappings.AccessorKeyword.default=defaultValues",
        "identifierMappings.AccessorKeyword.new=newEntries"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/accessorNames/kotlin"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/accessorNames/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.test {
    kotlin.srcDir(generateAccessorNames.flatMap { it.sourcesDirectory })
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names"))
}
tasks.named<Delete>("clean") {
    delete(guideInputOutput, guardOutput)
}
// Two object types that both have a field named `type` with the default nameConstants = FIELDS (#1282): generation must not report a name collision.
val generateTypeField = tasks.register<GenerateServerCode>("generateTypeField") {
    description = "Generates the name constants of two types that both have a field named type."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-field"))
    generatorOptions.set(listOf(
        "language=KOTLIN",
        "packageName=example.typefield",
        "nameConstants=FIELDS"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeField/kotlin"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeField/resources"))
    doFirst { cleanOutputs() }
}
kotlin.sourceSets.test {
    kotlin.srcDir(generateModelInterfaces.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateInputBeans.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateTypeNameSuffix.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateTypeGuards.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateTypeField.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateBeanConstructor.flatMap { it.sourcesDirectory })
}
sourceSets.test {
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards"))
}
kotlin.sourceSets.main {
    kotlin.srcDir(generateServerCode.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateGuideInputs.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateGuardContracts.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateGuardedCode.flatMap { it.sourcesDirectory })
    kotlin.srcDir(generateGuardedPlainCode.flatMap { it.sourcesDirectory })
}
// Only kapt lets the introspection of a hand-written class inherit the annotations of an interface getter, so the classes that check
// that are compiled for kapt only.
if (processor == "kapt") {
    kotlin.sourceSets.test {
        kotlin.srcDir("src/testKapt/kotlin")
    }
    sourceSets.test {
        resources.srcDir("src/testKapt/resources")
    }
}
sourceSets.main {
    resources.srcDir(generateServerCode.flatMap { it.resourcesDirectory })
    resources.srcDir(sharedSchemaRoot)
    resources.srcDir(guardSchemaRoot)
}

// The directory that the checks read the schema from; neither processor tracks the schema files by itself.
val graphqlSchemaDirs = files(sharedSchema, guardSchemaRoot.dir("graphql"))
val processorOptions = mapOf(
    "micronaut.graphql.tools.processor.schema.dirs" to graphqlSchemaDirs.files.joinToString(File.pathSeparator) { it.absolutePath },
    "micronaut.graphql.tools.processor.module.dir" to layout.projectDirectory.asFile.absolutePath,
)
if (processor == "ksp") {
    extensions.configure<KspExtension> {
        processorOptions.forEach { (key, value) -> arg(key, value) }
    }
} else {
    extensions.configure<KaptExtension> {
        arguments {
            processorOptions.forEach { (key, value) -> arg(key, value) }
        }
    }
}
tasks.matching { it.name.startsWith(processor) && it.name.endsWith("Kotlin") }.configureEach {
    inputs.files(graphqlSchemaDirs).withPropertyName("graphqlSchemaDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}
// The startup reads what the GraphQL processor writes on the Kotlin classes of the tests too (AccessorNamesBindingTest). The checks
// cover main only: the test resolvers bind schemas of their own.
dependencies {
    add("${processor}Test", projects.micronautGraphqlToolsProcessor)
}
if (processor == "ksp") {
    tasks.matching { it.name == "kspTestKotlin" }.configureEach {
        (this as com.google.devtools.ksp.gradle.KspAATask).commandLineArgumentProviders.add(
            CommandLineArgumentProvider { listOf("micronaut.graphql.tools.processor.checks=false") })
    }
} else {
    // kapt has no public way to give one of its tasks an option of its own
    tasks.matching { it.name == "kaptTestKotlin" }.configureEach {
        (this as org.jetbrains.kotlin.gradle.internal.KaptTask).annotationProcessorOptionProviders.add(
            listOf(CommandLineArgumentProvider { listOf("-Amicronaut.graphql.tools.processor.checks=false") }))
    }
}

// -Pmanifest.update rewrites the golden binding manifest (GeneratedManifestTest)
tasks.named<Test>("test") {
    systemProperty("codegen.kotlin.processor", processor)
    val update = providers.gradleProperty("manifest.update").isPresent
    val capture = providers.gradleProperty("codegen.kotlin.manifest.capture").isPresent
    if (update && capture) {
        throw GradleException("-Pcodegen.kotlin.manifest.capture requires the golden check. Remove -Pmanifest.update.")
    }
    if (update) {
        systemProperty("manifest.update", layout.projectDirectory.dir("src/test/resources/manifest").asFile.absolutePath)
    }
    if (capture) {
        val manifest = layout.buildDirectory.file("reports/binding-manifest.txt").get().asFile
        outputs.file(manifest)
        systemProperty("codegen.kotlin.manifest.output", manifest.absolutePath)
    }
}

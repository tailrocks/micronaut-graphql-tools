import io.micronaut.graphql.tools.codegen.GenerateServerCode

plugins {
    id("io.micronaut.build.internal.graphql-tools-license")
    id("io.micronaut.application")
    groovy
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

// The Groovy counterpart of test-suite-codegen-java (#189): the sources of the application's contracts and models are the Groovy output
// of the code generator, written by an internal build task and compiled by groovyc with this module. The resolvers in `example` only implement
// the generated contracts. The compile-time checks run in groovyc over the generated classes, like they do over hand-written ones.
dependencies {
    implementation(projects.micronautGraphqlTools)
    implementation(projects.micronautGraphqlToolsScalars)
    compileOnly(projects.micronautGraphqlToolsProcessor)
    implementation(mn.reactor)
    implementation(mn.groovy)
    runtimeOnly(mn.micronaut.jackson.databind)
    implementation(mnSecurity.micronaut.security.annotations)
    testImplementation(projects.micronautGraphqlToolsCodegen)
    testImplementation(mnTest.micronaut.test.spock)
    // Test scope: the request spec of the type-guard models runs the security module over them.
    testImplementation(mnSecurity.micronaut.security)
    testImplementation(projects.micronautGraphqlToolsSecurity)
    // GroovyRecordIntrospectionSpec: the Groovy AST transformations that build the introspection of its fixture
    testCompileOnly(mn.micronaut.inject.groovy)
    runtimeOnly(mnLogging.logback.classic)
}

application {
    mainClass.set("example.Application")
}

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

micronaut {
    version.set(libs.versions.micronaut.platform)
    runtime("netty")
    testRuntime("spock2")
    processing {
        incremental(true)
        annotations("example.*")
    }
}

// The Micronaut BOMs manage Groovy 4.0.28, which cannot read JDK 27 class files; 4.0.33 is the newest 4.0.x (as in test-suite-groovy).
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.apache.groovy") {
            useVersion(libs.versions.groovy.get())
            because("Groovy 4.0.33 reads JDK 27 class files; the BOM's 4.0.28 does not")
        }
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
    description = "Generates the Groovy contracts and models of the application from its schema."
    schemaDirectory.set(sharedSchema)
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.generated",
        "interfaceTypes.size=1", "interfaceTypes.0=@open",
        "inputOmission=ARGUMENT_VALUE",
        "resolverFields.size=1", "resolverFields.0=Book.summary",
        "identifierMappings.Query.class=classValue"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/serverCode/resources"))
    doFirst { cleanOutputs() }
}
val generateGuideInputs = tasks.register<GenerateServerCode>("generateGuideInputs") {
    description = "Generates the input examples shown in the guide."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/guide-inputs"))
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.guide.inputs",
        "inputOmission=ARGUMENT_VALUE",
        "omissionFields.size=2", "omissionFields.0=ContactPatch.*", "omissionFields.1=Address.city"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(guideInputOutput.dir("groovy"))
    resourcesDirectory.set(guideInputOutput.dir("resources"))
    doFirst { cleanOutputs() }
    doLast {
        listOf("Contact", "ContactPatch").forEach { name ->
            val source = sourcesDirectory.get().file("example/guide/inputs/model/$name.groovy").asFile
            val generated = source.readText()
            if (!generated.contains("// tag::input[]")) {
                source.writeText("// tag::input[]\n$generated\n// end::input[]\n")
            }
        }
    }
}
// The guards of an interface field on the Groovy classes that implement it: the annotation is mapped from a directive, as a security setup does.
val generateInterfaceGuards = tasks.register<GenerateServerCode>("generateInterfaceGuards") {
    description = "Generates the Groovy models whose interface fields carry a mapped directive annotation."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/interface-guards"))
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.guards",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")",
        "directiveAnnotations.staff=io.micronaut.security.annotation.Secured(\"STAFF\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/interfaceGuards/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/interfaceGuards/resources"))
    doFirst { cleanOutputs() }
}
// An interface field whose name has a lower-case first and an upper-case second letter (aB): Groovy writes its getter as getaB, so the interface and
// the implementing classes, guarded or not, have to declare that name (compile only, with a read in the test).
val generateAccessorCase = tasks.register<GenerateServerCode>("generateAccessorCase") {
    description = "Generates the Groovy models that implement an interface with a field named aB."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-case"))
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.accessorcase",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/accessorCase/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/accessorCase/resources"))
    doFirst { cleanOutputs() }
}
// An open interface whose generated name carries a type-name suffix: its @GraphQLType keeps the schema name.
val generateTypeNameSuffix = tasks.register<GenerateServerCode>("generateTypeNameSuffix") {
    description = "Generates an open Groovy interface whose generated name carries a type-name suffix."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-name-suffix"))
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.typenamesuffix",
        "typeNameSuffix=Dto",
        "interfaceTypes.size=1", "interfaceTypes.0=@open"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeNameSuffix/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeNameSuffix/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.test {
    groovy.srcDir(generateTypeNameSuffix.flatMap { it.sourcesDirectory })
}
// A guard directive on an object type, mapped to the Secured annotation: the models of the type-guard test (#1218); the annotation is on the generated class only.
val generateTypeGuards = tasks.register<GenerateServerCode>("generateTypeGuards") {
    description = "Generates the models whose object type carries a mapped guard directive."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards/generator"))
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.typeguard",
        "directiveAnnotations.admin=io.micronaut.security.annotation.Secured(\"ADMIN\")"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeGuards/resources"))
    doFirst { cleanOutputs() }
}
// The bean options on Groovy, which already writes mutable classes with the positional constructor: the output is the one of the defaults, and it
// has to compile. Test sources only, in a package of their own (compile only).
val generateBeanOptions = tasks.register<GenerateServerCode>("generateBeanOptions") {
    description = "Generates the guide inputs with the options modelStyle BEAN, beanConstructor ALL_ARGS and inputStyle BEAN."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/guide-inputs"))
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.beanoptions",
        "modelStyle=BEAN", "beanConstructor=ALL_ARGS", "inputStyle=BEAN",
        "inputOmission=ARGUMENT_VALUE",
        "omissionFields.size=2", "omissionFields.0=ContactPatch.*", "omissionFields.1=Address.city"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/beanOptions/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/beanOptions/resources"))
    doFirst { cleanOutputs() }
}
// Open interfaces with field names whose accessor Micronaut introspects under another name (iOSVersion, aB, Upper): an application binds them.
val generateAccessorNames = tasks.register<GenerateServerCode>("generateAccessorNames") {
    description = "Generates the open interfaces and models with unusual accessor names."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names/accessor-names-types"))
    generatorOptions.set(listOf(
        "language=GROOVY", "packageName=example.accessornames",
        "interfaceTypes.size=1", "interfaceTypes.0=@asInterface",
        "identifierMappings.AccessorDevice.iPadVersion=ipadVersion",
        "identifierMappings.AccessorKeyword.case=caseValue",
        "identifierMappings.AccessorKeyword.default=defaultValues",
        "identifierMappings.AccessorKeyword.new=newEntries"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/accessorNames/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/accessorNames/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.test {
    groovy.srcDir(generateAccessorNames.flatMap { it.sourcesDirectory })
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/accessor-names"))
}
tasks.named<Delete>("clean") {
    delete(guideInputOutput)
}
sourceSets.test {
    groovy.srcDir(generateBeanOptions.flatMap { it.sourcesDirectory })
    groovy.srcDir(generateTypeGuards.flatMap { it.sourcesDirectory })
    groovy.srcDir(generateAccessorCase.flatMap { it.sourcesDirectory })
    resources.srcDir(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-guards"))
}
// Two object types that both have a field named `type` with the default nameConstants = FIELDS (#1282): generation must not report a name collision.
val generateTypeField = tasks.register<GenerateServerCode>("generateTypeField") {
    description = "Generates the name constants of two types that both have a field named type."
    schemaDirectory.set(rootProject.layout.projectDirectory.dir("config/codegen-suites/type-field"))
    generatorOptions.set(listOf(
        "language=GROOVY",
        "packageName=example.typefield",
        "nameConstants=FIELDS"))
    launcher.set(rootProject.layout.projectDirectory.file("config/server-codegen/GenerateServerCode.java"))
    generatorClasspath.from(serverCodegen)
    sourcesDirectory.set(layout.buildDirectory.dir("generated/typeField/groovy"))
    resourcesDirectory.set(layout.buildDirectory.dir("generated/typeField/resources"))
    doFirst { cleanOutputs() }
}
sourceSets.main {
    groovy.srcDir(generateTypeField.flatMap { it.sourcesDirectory })
    groovy.srcDir(generateServerCode.flatMap { it.sourcesDirectory })
    groovy.srcDir(generateGuideInputs.flatMap { it.sourcesDirectory })
    groovy.srcDir(generateInterfaceGuards.flatMap { it.sourcesDirectory })
    resources.srcDir(generateServerCode.flatMap { it.resourcesDirectory })
    resources.srcDir(sharedSchemaRoot)
}

// The schema that the compile-time checks read. The Groovy compiler reads its options from system properties, so it runs in its own JVM
// (the default); the schema is an input of the task, so that an edit recompiles.
val graphqlSchemaDirs = files(sharedSchema)
tasks.named<GroovyCompile>("compileGroovy") {
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.schema.dirs=" +
        graphqlSchemaDirs.files.joinToString(File.pathSeparator) { it.absolutePath })
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.module.dir=" + layout.projectDirectory.asFile.absolutePath)
    inputs.files(graphqlSchemaDirs).withPropertyName("graphqlSchemaDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}

// -Pmanifest.update rewrites the golden binding manifest (GeneratedManifestSpec)
tasks.named<Test>("test") {
    providers.gradleProperty("manifest.update").orNull?.let {
        systemProperty("manifest.update", layout.projectDirectory.dir("src/test/resources/manifest").asFile.absolutePath)
    }
}

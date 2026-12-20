import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

plugins {
    id("io.micronaut.build.internal.graphql-tools-plain-module")
}

// The code generator (#193): a plain Java library that the Gradle and Maven plugins call. It runs on the build's class path, never
// on an application's, and compiles with --release 17 like the other modules, because the plugins run on JDK 17. graphql-java is
// the parser only. The sourcegen generator is declared non-transitive: only its JavaPoet fork is used, and the fork runs with the
// JDK alone. The Micronaut platform manages the version of the sourcegen generator and, for KotlinPoet, of the artifact that Gradle resolves (libs.versions.toml has the JVM artifact).
dependencies {
    implementation(platform(libs.micronaut.platform))
    api(mnGraphql.graphql.java)
    implementation("io.micronaut.sourcegen:micronaut-sourcegen-generator-java") {
        isTransitive = false
    }
    implementation(libs.kotlinpoet.jvm)
    // KotlinPoet needs the Kotlin 2.0 library, and the Micronaut BOM, which the published POM imports, pins 1.9: a Maven consumer would get
    // the pin, so the library is declared here and the published POM carries the resolved version.
    implementation("org.jetbrains.kotlin:kotlin-stdlib")

    testImplementation(mnTest.micronaut.test.spock)
    // ScalarPresetsSpec compares the presets with the runtime catalog and the standard scalars.
    testImplementation(projects.micronautGraphqlToolsBinding)
    testImplementation(projects.micronautGraphqlToolsScalars)
    // ModelRecordSpec compiles the generated records, which use @GraphQLType and the JSpecify annotations.
    testImplementation(projects.micronautGraphqlTools)
    testImplementation("org.jspecify:jspecify")
    // The client emitter specs (#671) compile the generated client sources with the compile-time checks of the client (the visitor of the
    // processor module, the Micronaut inject and Serde processors) and decode responses with Micronaut Serialization.
    testImplementation(projects.micronautGraphqlToolsClient)
    testImplementation(projects.micronautGraphqlToolsProcessor)
    testImplementation(mn.micronaut.inject.java)
    testImplementation(mnSerde.micronaut.serde.jackson)
    testImplementation(mnSerde.micronaut.serde.processor)
    testRuntimeOnly(mnLogging.logback.classic)
}

// What the generated client sources compile against, as the guide documents it: the client module and the JSON implementation of
// Micronaut Serialization, with whatever they bring (JSpecify, the Jackson annotations and the Micronaut APIs), and nothing else.
val generatedClientClasspath by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}
// The same, as an application runs it: the class path that the decoding tests start Micronaut Serialization on.
val generatedClientRuntimeClasspath by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}
// The same with an embedded HTTP server and graphql-java, for the specs that run a generated client against a server of their own.
val generatedClientServerClasspath by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}
// The same as a server that has the scalars of the library, for the specs that run a generated client against the date and time scalars
// of a server with the graphql-java-datetime profile (ClientDateTimeCompatibilitySpec).
val generatedClientScalarsServerClasspath by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}
// What the generated server sources compile against: the library (the resolver markers, the annotations and ArgumentValue) and what it
// exposes (graphql-java and the Micronaut annotations), the reactive streams API for the subscription return type, and kotlinx-coroutines for a Flow. The Kotlin specs
// (KotlinInMemoryCompiler) compile the Kotlin output against it with the compiler below.
val generatedServerClasspath by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}
// The Kotlin compiler that compiles the Kotlin callers of the generated Java (CodegenKotlinCallerSpec). Its version is the Kotlin of the
// test suites, which the Micronaut BOM does not manage (it manages 1.9.x); the compiler runs in a process of its own with this class path.
val kotlinCompiler by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}
// The oracle of the differential test of the legacy nested type names (#967): the compiler of the older generated-types client line, with its
// own dependencies, which the test runs in a class loader of its own. It is optional on a developer machine: when it cannot be resolved (offline), the
// test skips itself. When the CI environment variable is set, a failed resolution fails the test task instead, so that CI never reports a green skip.
val legacyCompiler by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}
dependencies {
    legacyCompiler(libs.apollo.legacy.compiler)
    generatedClientClasspath(platform(libs.micronaut.platform))
    generatedClientClasspath(projects.micronautGraphqlToolsClient)
    generatedClientClasspath(mnSerde.micronaut.serde.jackson)
    generatedClientRuntimeClasspath(platform(libs.micronaut.platform))
    generatedClientRuntimeClasspath(projects.micronautGraphqlToolsClient)
    generatedClientRuntimeClasspath(mnSerde.micronaut.serde.jackson)
    generatedClientRuntimeClasspath(mnLogging.logback.classic)
    generatedClientServerClasspath(platform(libs.micronaut.platform))
    generatedClientServerClasspath(projects.micronautGraphqlToolsClient)
    generatedClientServerClasspath(mnSerde.micronaut.serde.jackson)
    generatedClientServerClasspath(mn.micronaut.http.server.netty)
    generatedClientServerClasspath(mn.micronaut.http.client)
    generatedClientServerClasspath(mnGraphql.graphql.java)
    generatedClientServerClasspath(mnLogging.logback.classic)
    generatedClientScalarsServerClasspath(platform(libs.micronaut.platform))
    generatedClientScalarsServerClasspath(projects.micronautGraphqlToolsClient)
    generatedClientScalarsServerClasspath(projects.micronautGraphqlToolsScalars)
    generatedClientScalarsServerClasspath(mnSerde.micronaut.serde.jackson)
    generatedClientScalarsServerClasspath(mn.micronaut.http.server.netty)
    generatedClientScalarsServerClasspath(mn.micronaut.http.client)
    generatedClientScalarsServerClasspath(mnGraphql.graphql.java)
    generatedClientScalarsServerClasspath(mnLogging.logback.classic)
    kotlinCompiler(libs.kotlin.compiler.embeddable)
    generatedServerClasspath(platform(libs.micronaut.platform))
    generatedServerClasspath(projects.micronautGraphqlTools)
    generatedServerClasspath("org.reactivestreams:reactive-streams")
    generatedServerClasspath(mn.kotlinx.coroutines.core)
}

// The version of this build is the version that the generator stamps on its output (CodegenVersionFile): a build-time resource, so that
// the two cannot drift apart.
val codegenVersionDir = layout.buildDirectory.dir("generated/resources/codegen-version")
val generateCodegenVersion = tasks.register("generateCodegenVersion") {
    description = "Writes the version of this build to a resource that the generator reads."
    val version = project.version.toString()
    val output = codegenVersionDir.map { it.file("io/micronaut/graphql/tools/codegen/schema/codegen-version.properties") }
    inputs.property("version", version)
    outputs.file(output)
    doLast {
        output.get().asFile.apply {
            parentFile.mkdirs()
            writeText("version=$version\n")
        }
    }
}
sourceSets.main {
    resources.srcDir(codegenVersionDir)
}
tasks.processResources {
    dependsOn(generateCodegenVersion)
}
tasks.withType<Jar>().configureEach {
    dependsOn(generateCodegenVersion)
}

// The generator is a build-time library: no Gradle API, no Maven API and no Micronaut runtime or injection on a main classpath, and
// no other module of this repository. The BOMs that manage the versions are not dependencies. The check reads the resolved components by their identifier, as checkNoGraphQLJava of the
// client does.
// micronaut-module-info is a compile-only helper that the micronaut-build base module plugin adds to every module's compile classpath
// (the generated module descriptor needs it). It is on compileClasspath only, not on runtimeClasspath, and not in the published POM,
// so only that classpath may hold it. Any other io.micronaut dependency fails the check on either classpath.
val compileOnlyBuildHelpers = setOf("io.micronaut:micronaut-module-info")
val checkNoBuildToolOrRuntimeDependency = tasks.register("checkNoBuildToolOrRuntimeDependency") {
    description = "Fails when a main classpath of this module contains a Gradle, Maven or Micronaut runtime dependency."
    group = "verification"
    val classpaths = listOf("compileClasspath", "runtimeClasspath")
    val components = classpaths.associateWith { name ->
        configurations.named(name).map { configuration ->
            configuration.incoming.resolutionResult.allComponents.map { component ->
                when (val id = component.id) {
                    is ProjectComponentIdentifier -> "project ${id.projectPath}"
                    is ModuleComponentIdentifier -> "${id.group}:${id.module}"
                    else -> id.displayName
                }
            }
        }
    }
    inputs.property("components", providers.provider { components.mapValues { (_, c) -> c.get() } })
    doLast {
        val self = "project ${project.path}"
        val forbidden = classpaths.flatMap { name ->
            components.getValue(name).get()
                .filter { !it.endsWith("-bom") && !it.endsWith(":micronaut-platform") && it != self }
                .filter { !(name == "compileClasspath" && it in compileOnlyBuildHelpers) }
                .filter {
                    it.startsWith("project ") || it.startsWith("org.gradle") || it.startsWith("dev.gradleplugins:") ||
                        it.startsWith("org.apache.maven") || it.startsWith("io.micronaut:") || it.startsWith("io.micronaut.graphql.tools:")
                }
                .map { "$it on $name" }
        }
        check(forbidden.isEmpty()) {
            "graphql-tools-codegen must not depend on Gradle, Maven, Micronaut runtime or another module of this repository, found: $forbidden"
        }
    }
}
tasks.named("check") {
    dependsOn(checkNoBuildToolOrRuntimeDependency)
}

// GitHub Actions sets CI=true; an empty or "false" CI is a local run
val ciBuild = providers.environmentVariable("CI").map { it.isNotBlank() && !it.equals("false", ignoreCase = true) }.orElse(false)
tasks.named<Test>("test") {
    inputs.files(generatedClientClasspath).withPropertyName("generatedClientClasspath")
    inputs.files(generatedClientRuntimeClasspath).withPropertyName("generatedClientRuntimeClasspath")
    inputs.files(kotlinCompiler).withPropertyName("kotlinCompiler")
    inputs.files(generatedServerClasspath).withPropertyName("generatedServerClasspath")
    inputs.files(generatedClientScalarsServerClasspath).withPropertyName("generatedClientScalarsServerClasspath")
    inputs.property("legacyCompilerVersion", libs.versions.apollo.legacy.compiler)
    // a run that skipped the oracle specs must not stand in for a CI run, which fails instead
    inputs.property("ci", ciBuild)
    // resolved when the task runs, so that the jar of the client module is built first
    doFirst {
        systemProperty("codegen.client.classpath", generatedClientClasspath.asPath)
        systemProperty("codegen.client.runtime.classpath", generatedClientRuntimeClasspath.asPath)
        systemProperty("codegen.client.server.classpath", generatedClientServerClasspath.asPath)
        systemProperty("codegen.client.scalars.server.classpath", generatedClientScalarsServerClasspath.asPath)
        systemProperty("codegen.kotlin.compiler", kotlinCompiler.asPath)
        systemProperty("codegen.server.classpath", generatedServerClasspath.asPath)
        // On CI the oracle must resolve: a resolution failure propagates as Gradle's own error (which the retry wrapper of CI recognises as a
        // download failure), and an empty classpath fails, so the Legacy*Spec differential specs cannot skip silently. Locally they skip offline.
        val legacyClasspath = if (ciBuild.get()) {
            legacyCompiler.resolve().joinToString(File.pathSeparator).ifEmpty {
                throw GradleException("CI is set and the legacy-oracle compiler (configuration legacyCompiler) resolved to no files")
            }
        } else {
            runCatching { legacyCompiler.resolve().joinToString(File.pathSeparator) }.getOrElse { "" }
        }
        systemProperty("codegen.legacy.classpath", legacyClasspath)
    }
    // OptionsDocumentationSpec reads the Javadoc of Options behind Gradle's back.
    systemProperty("codegen.sources", layout.projectDirectory.dir("src/main/java/io/micronaut/graphql/tools/codegen").asFile.absolutePath)
    systemProperty("codegen.version", project.version.toString())
    systemProperty("codegen.readme", layout.projectDirectory.file("README.md").asFile.absolutePath)
    inputs.file(layout.projectDirectory.file("README.md")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("codegenReadme")
    // CodegenGuideSpec reads the code generation pages of the guide and the samples and golden files that they include.
    systemProperty("codegen.repository", rootProject.layout.projectDirectory.asFile.absolutePath)
    inputs.files(rootProject.layout.projectDirectory.dir("src/main/docs/guide").asFileTree.matching { include("codegen.adoc", "codegen/**") })
        .withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("codegenGuide")
    inputs.files(rootProject.layout.projectDirectory.dir("test-suite-build/samples").asFileTree.matching { include("codegen-application*/**", "client-convention/**", "client-layouts/**", "gradle-plugin-client/**", "maven-plugin-*/**") })
        .withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("codegenGuideSamples")
    inputs.files(layout.projectDirectory.dir("src/main/java").asFileTree)
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("codegenSources")
}

// The specs that compile generated code with kotlinc or javac per golden do not depend on the graphql-java leg or on the JDK beyond its
// bounds. -Pcodegen.goldens.skip=true (CI: every job except JDK 25 default and JDK 17) leaves them to those two jobs; the schema, IR and
// option specs still run everywhere. Without the property every spec runs.
if (providers.gradleProperty("codegen.goldens.skip").orNull == "true") {
    tasks.named<Test>("test") {
        listOf("KotlinEmitterSpec", "ClientIdentifierSpec", "ModelWidthSpec", "ClientScalarWireSpec", "LegacyFragmentNamesSpec",
            "IdentifierMappingsSpec", "DirectiveAnnotationsSpec", "ClientScalarOptionsSpec").forEach { exclude("**/$it*") }
    }
}

// The golden harness (#192) reads the snapshots from the source tree and rewrites them in place with -PupdateGolden.
val updateGolden = providers.gradleProperty("updateGolden").isPresent
tasks.named<Test>("test") {
    systemProperty("codegen.golden.dir", layout.projectDirectory.dir("src/test/resources/golden").asFile.absolutePath)
    systemProperty("codegen.golden.update", updateGolden.toString())
    if (updateGolden) {
        outputs.upToDateWhen { false }
    }
}

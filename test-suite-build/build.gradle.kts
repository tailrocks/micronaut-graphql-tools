plugins {
    id("io.micronaut.build.internal.graphql-tools-license")
    java
}

// The build wiring of the compile-time checks (#290): sample projects that apply the processor the way a consumer does, built by
// Gradle TestKit and Maven against the library published to the repository of this build. Nothing here is published.
//   samples/     the projects; their build files carry the tagged snippets that the guide includes
//   src/test     the specs that build the samples and assert the outcomes
// The specs run in their own task, buildToolsTest, which `check` does not run: the CI job `build tools` runs it once.

repositories {
    mavenCentral()
}

// The root build's download retry settings, which every nested build repeats in its own gradle.properties (see NestedBuildProperties).
val downloadRetry = io.micronaut.graphql.tools.nestedbuild.NestedBuildProperties.downloadRetry(rootProject.file("gradle.properties").readText())

java {
    sourceCompatibility = JavaVersion.toVersion("21")
    targetCompatibility = JavaVersion.toVersion("21")
}

dependencies {
    testImplementation(platform(libs.micronaut.platform))
    testImplementation(gradleTestKit())
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val libraryModules = listOf(":micronaut-graphql-tools", ":micronaut-graphql-tools-binding", ":micronaut-graphql-tools-processor",
    ":micronaut-graphql-tools-bom", ":micronaut-graphql-tools-client", ":micronaut-graphql-tools-codegen", ":micronaut-graphql-tools-maven-plugin",
    ":micronaut-graphql-tools-gradle-plugin")

// The library as a consumer resolves it: the modules above, published to the build repository of the root project.
val publishLibrary by tasks.registering {
    description = "Publishes the library modules to build/repo."
    libraryModules.forEach { dependsOn("$it:publishAllPublicationsToBuildRepository") }
}

// The samples resolve the library from this repository, with the registration that the published processor jar has: the visitor and only the visitor.
val sampleRepository = rootProject.layout.buildDirectory.dir("repo")

// The plugin versions of the samples are the ones of the root build, so that a bump (or the Kotlin canary's rewrite) moves them.
fun pluginPin(id: String): String =
    Regex("""id\("${Regex.escape(id)}"\) version "([^"]+)"""")
        .find(rootProject.file("build.gradle.kts").readText())?.groupValues?.get(1)
        ?: throw GradleException("The root build.gradle.kts has no version for the plugin $id")

val samples = layout.projectDirectory.dir("samples")
val buildToolsTest by tasks.registering(Test::class) {
    description = "Builds the sample projects with Gradle TestKit and Maven and asserts the outcomes."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    // the CI log shows each spec and the outcomes that the specs record
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    dependsOn(publishLibrary)
    doFirst {
        delete(layout.buildDirectory.dir("reports/build-tools"))
    }
    inputs.files(samples).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("samples")
    inputs.dir(sampleRepository).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("sampleRepository")
    systemProperty("sample.dir", samples.asFile.absolutePath)
    systemProperty("sample.repository", sampleRepository.get().asFile.absolutePath)
    systemProperty("sample.work", layout.buildDirectory.dir("sample-work").get().asFile.absolutePath)
    systemProperty("sample.report", layout.buildDirectory.dir("reports/build-tools").get().asFile.absolutePath)
    systemProperty("sample.gradle-user-home", gradle.gradleUserHomeDir.absolutePath)
    systemProperty("sample.graphql-tools.version", providers.gradleProperty("projectVersion").get())
    systemProperty("sample.micronaut.platform", libs.versions.micronaut.platform.get())
    systemProperty("sample.micronaut.core-floor", libs.versions.micronaut.core.floor.get())
    systemProperty("sample.offline", gradle.startParameter.isOffline.toString())
    systemProperty("sample.download-retry", downloadRetry.joinToString(";"))
    systemProperty("sample.micronaut-gradle-plugin", pluginPin("io.micronaut.application"))
    systemProperty("sample.kotlin", pluginPin("org.jetbrains.kotlin.jvm"))
    systemProperty("sample.apollo-kotlin", libs.versions.apollo.kotlin.get())
    systemProperty("sample.ksp", pluginPin("com.google.devtools.ksp"))
    systemProperty("sample.groovy", libs.versions.groovy.get())
    systemProperty("sample.gradle.version", gradle.gradleVersion)
    outputs.upToDateWhen { false }
}
// The compile time of the checks (#418): gradle-profiler scenarios (profiler/compile-time.scenarios) run against copies of the samples,
// and a budget (profiler/compile-time-budget.properties) that the measured times must stay under.
//   compileTimeProfile  needs gradle-profiler on the PATH (or -PgradleProfiler=<path>) and the network; -Pprofiler.warmups and
//                       -Pprofiler.iterations set the number of builds of each scenario
//   compileTimeBudget   fails when a measured median exceeds its budget; writes build/reports/compile-time/report.md
val profilerDir = layout.projectDirectory.dir("profiler")
val profilerProjects = layout.buildDirectory.dir("profiler/projects")
val profilerOutput = layout.buildDirectory.dir("profiler/output")
val profilerWarmups = providers.gradleProperty("profiler.warmups").orElse("2")
val profilerIterations = providers.gradleProperty("profiler.iterations").orElse("5")
val allProfiledSamples = listOf("java-gradle", "kotlin-ksp", "kotlin-kapt", "groovy-gradle", "multi-module-gradle",
    "java-client-gradle", "kotlin-ksp-client", "groovy-client-gradle")
// -Pprofiler.samples=a,b and -Pprofiler.edits=clean,edit narrow a run (the pull request job of CI): `edit` is the schema edit, or the
// document edit of a client sample. The default is every sample and every edit (clean, body, edit), which the nightly job runs.
fun listProperty(name: String, known: List<String>): List<String> {
    val chosen = providers.gradleProperty(name).orNull?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: return known
    val unknown = chosen - known.toSet()
    if (unknown.isNotEmpty() || chosen.isEmpty()) throw GradleException("-P$name names $unknown, known: $known")
    return chosen
}
val profiledSamples = listProperty("profiler.samples", allProfiledSamples)
val profilerEdits = listProperty("profiler.edits", listOf("clean", "body", "edit"))

fun profiledProperties(): String = (listOf(
    "graphqlToolsRepository=" + sampleRepository.get().asFile.toURI(),
    "graphqlToolsVersion=" + providers.gradleProperty("projectVersion").get(),
    "micronautPlatformVersion=" + libs.versions.micronaut.platform.get(),
    "micronautGradlePluginVersion=" + pluginPin("io.micronaut.application"),
    "kotlinVersion=" + pluginPin("org.jetbrains.kotlin.jvm"),
    "kspVersion=" + pluginPin("com.google.devtools.ksp"),
    "groovyVersion=" + libs.versions.groovy.get(),
    "org.gradle.vfs.watch=false",
    "org.gradle.jvmargs=-Xmx1g -Dfile.encoding=UTF-8",
    ) + downloadRetry + "").joinToString("\n")

val prepareCompileTimeProfile by tasks.registering(Sync::class) {
    description = "Copies the profiled samples with the properties and the init script that the scenarios need."
    dependsOn(publishLibrary)
    profiledSamples.forEach { from(samples.dir(it)) { into(it) } }
    profiledSamples.forEach { from(profilerDir.file("profiler.init.gradle.kts")) { into(it) } }
    into(profilerProjects)
    doLast {
        profiledSamples.forEach { profilerProjects.get().dir(it).file("gradle.properties").asFile.writeText(profiledProperties()) }
    }
}

// The nested builds of CI (the profiled samples above, and the Kotlin corpus builds of graphql-tools-processor) resolve their plugin classpath
// on their own, and it is not the classpath of this build: the root build holds the Micronaut, Kotlin, KSP and shadow plugins together, and
// Gradle's conflict resolution lifts commons-io 2.16.1 to 2.22.0 and kotlin-daemon-client 2.3.21 to 2.4.10 there, while a sample or a
// corpus build that applies fewer plugins keeps the older versions. The seeded dependency cache (GRADLE_RO_DEP_CACHE) holds only what
// this build resolved, so those jars came from Maven Central or the plugin portal on every run, and an HTTP 429 or a 404 there failed the
// nested build (#1635). `prepareNestedBuildSeed` writes the nested builds as plain projects, without the library under test, so that the
// `dependency-cache` job can resolve their classpaths into the seed (.github/gradle/resolve-all-dependencies.init.gradle.kts).
// The samples that `buildToolsTest` builds beyond the profiled ones apply no plugin from a remote repository, or the same plugins as a
// profiled one (the *-generated samples: the Kotlin plugins of kotlin-ksp and kotlin-kapt, plus this project's plugin from build/repo), so
// the profiled samples cover their classpaths. The exception is schema-export-gradle, which also applies the Apollo Kotlin plugin: no
// profiled sample does, so its classpath comes from the repositories (through the retry settings).
// The case builds of the Kotlin corpus add external dependencies of their own (the Kotlin standard library, kotlinx-coroutines, the Micronaut
// processors and the platform that manages them) to the plugin classpath. They are listed in one file that KotlinBatchCompiler and
// KotlinClientBatch read as well (kotlinCorpusDependencies below), and the `case` and `client` projects of the `corpus-kotlin` seed declare
// them: a case build that asked Maven Central for kotlinx-coroutines failed the `kotlin corpus` job on an HTTP 429 (#1654). The seed
// projects apply the Kotlin, KSP and kapt plugins so that the same configurations exist, which also seeds the compiler and KSP
// classpaths that a case build resolves; the project's own modules are not declared (no repository holds them).
// What the seed does not hold: the TestKit builds of the Gradle plugin on Gradle 8.14 (`lowestGradle`). The seed is resolved by the Gradle of
// the wrapper, and a plugin that publishes one variant per Gradle version (the Kotlin plugin) can resolve other jars on 8.14. Seeding those
// would need a second Gradle distribution and its own resolution in the job for a handful of jars, so those runs rely on the retry settings.
val nestedBuildSeed = layout.buildDirectory.dir("nested-build-seed")
// The external dependencies of the Kotlin corpus case builds (KotlinBatchCompiler.dependencyLines reads the same file).
val kotlinCorpusDependencies = rootProject.file("graphql-tools-processor/src/test/resources/kotlin-corpus-dependencies.txt")
fun kotlinCorpusDependencyLines(build: String): String {
    val line = Regex("^(?:(case|client):\\s*)?(.*)$")
    return kotlinCorpusDependencies.readLines().map { line.matchEntire(it.trim())!!.destructured }
        .filter { (tag, body) -> body.isNotEmpty() && !body.startsWith("#") && (tag.isEmpty() || tag == build) }
        .joinToString("\n") { (_, body) -> "    " + body.replace("@micronaut@", libs.versions.micronaut.platform.get()) }
}
val prepareNestedBuildSeed by tasks.registering(Sync::class) {
    description = "Writes the nested builds that CI runs (the profiled samples, the Kotlin corpus build) for the dependency seed to resolve."
    allProfiledSamples.forEach { from(samples.dir(it)) { into(it); exclude("build/**", ".gradle/**") } }
    into(nestedBuildSeed)
    val kotlin = pluginPin("org.jetbrains.kotlin.jvm")
    val ksp = pluginPin("com.google.devtools.ksp")
    // What doLast writes is not a file input: a pin or a version of the properties moves the written files, so it is a declared input,
    // and the task runs again when one changes (#1637). The retry lines are inputs through profiledProperties() as well.
    inputs.property("kotlinPin", kotlin)
    inputs.property("kspPin", ksp)
    inputs.file(kotlinCorpusDependencies).withPropertyName("kotlinCorpusDependencies").withPathSensitivity(PathSensitivity.NONE)
    inputs.property("micronautPlatform", libs.versions.micronaut.platform)
    inputs.property("profiledProperties", profiledProperties())
    doLast {
        allProfiledSamples.forEach { nestedBuildSeed.get().dir(it).file("gradle.properties").asFile.writeText(profiledProperties()) }
        // KotlinBatchCompiler.build: the plugins of the root project of a Kotlin corpus build, at the pins of the root build.
        // the same pluginManagement as KotlinBatchCompiler and the TestKit builds write: Maven Central before the plugin portal (#1657)
        val pluginPortal = io.micronaut.graphql.tools.nestedbuild.NestedBuildProperties.pluginRepositories
        nestedBuildSeed.get().dir("corpus-kotlin").asFile.apply {
            mkdirs()
            resolve("settings.gradle.kts").writeText(pluginPortal + "rootProject.name = \"corpus-kotlin\"\ninclude(\"case\", \"client\")\n")
            resolve("build.gradle.kts").writeText(
                "plugins {\n    id(\"org.jetbrains.kotlin.jvm\") version \"$kotlin\" apply false\n    id(\"com.google.devtools.ksp\") version \"$ksp\" apply false\n" +
                    "    id(\"org.jetbrains.kotlin.kapt\") version \"$kotlin\" apply false\n}\n")
            // KotlinBatchCompiler.writeProject and KotlinClientBatch.writeProject: the plugins and repositories of a case build, and its external
            // dependencies. The seed applies KSP and kapt together; a case build applies one of them.
            listOf("case", "client").forEach { build ->
                resolve(build).apply {
                    mkdirs()
                    resolve("build.gradle.kts").writeText(
                        "plugins {\n    id(\"org.jetbrains.kotlin.jvm\")\n    id(\"com.google.devtools.ksp\")\n    id(\"org.jetbrains.kotlin.kapt\")\n}\n\n" +
                            "repositories {\n    mavenCentral()\n}\n\ndependencies {\n${kotlinCorpusDependencyLines(build)}\n}\n")
                }
            }
        }
        // The TestKit builds of the Gradle plugin (graphql-tools-gradle-plugin, functionalTest) apply the Kotlin plugin alone as well as with
        // KSP or kapt. Resolved alone it can keep versions that the three together lift (the conflict resolution above), so it is its own project.
        nestedBuildSeed.get().dir("plugin-kotlin").asFile.apply {
            mkdirs()
            resolve("settings.gradle.kts").writeText(pluginPortal + "rootProject.name = \"plugin-kotlin\"\n")
            resolve("build.gradle.kts").writeText("plugins {\n    id(\"org.jetbrains.kotlin.jvm\") version \"$kotlin\" apply false\n}\n")
        }
        listOf("corpus-kotlin", "plugin-kotlin").forEach {
            nestedBuildSeed.get().dir(it).file("gradle.properties").asFile.writeText((downloadRetry + "").joinToString("\n"))
        }
    }
}

val compileTimeProfile by tasks.registering(Exec::class) {
    description = "Runs the gradle-profiler scenarios of the compile-time checks."
    group = "verification"
    dependsOn(prepareCompileTimeProfile)
    inputs.dir(profilerDir).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.upToDateWhen { false }
    environment("PROFILER_EDITS", profilerEdits.joinToString(" "))
    environment("COMPILE_TIME_PROFILE_RETRY_ATTEMPT",
        providers.gradleProperty("compileTimeProfileRetryAttempt").getOrElse(""))
    commandLine(profilerDir.file("run.sh").asFile.absolutePath, providers.gradleProperty("gradleProfiler").getOrElse("gradle-profiler"),
        profilerProjects.get().asFile.absolutePath, profilerOutput.get().asFile.absolutePath, profilerWarmups.get(), profilerIterations.get(), gradle.gradleVersion)
}

val compileTimeBudget by tasks.registering(JavaExec::class) {
    description = "Fails when a measured compile time exceeds the budget; writes the per-module report."
    group = "verification"
    dependsOn(compileTimeProfile, tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.micronaut.graphql.tools.buildtools.CompileTimeBudget")
    args(profilerOutput.get().asFile.absolutePath, profilerDir.file("compile-time-budget.properties").asFile.absolutePath,
        layout.buildDirectory.file("reports/compile-time/report.md").get().asFile.absolutePath, profilerIterations.get())
    if (profiledSamples != allProfiledSamples || profilerEdits != listOf("clean", "body", "edit")) {
        args(profiledSamples.joinToString(","), profilerEdits.joinToString(","))
    }
}

// The generation of a large schema (#130): gradle-profiler scenarios (profiler/generation.scenarios) run against a copy of the
// generation-perf sample, whose schema (1,000 types, 20,000 fields) SyntheticSchema writes.
//   generationPerf  needs gradle-profiler on the PATH (or -PgradleProfiler=<path>) and the network; writes
//                   build/reports/generation-perf/report.md; fails when an unchanged build runs the generator
//                   or a measured time exceeds its budget (profiler/generation-budget.properties)
val generationProjects = layout.buildDirectory.dir("generation-perf/projects")
val generationOutput = layout.buildDirectory.dir("generation-perf/output")

val prepareGenerationPerf by tasks.registering(Sync::class) {
    description = "Copies the generation-perf sample with the properties and the init script of the scenarios."
    dependsOn(publishLibrary)
    from(samples.dir("generation-perf")) { into("generation-perf") }
    from(profilerDir.file("generation.init.gradle.kts")) { into("generation-perf") }
    into(generationProjects)
    doLast {
        generationProjects.get().dir("generation-perf").file("gradle.properties").asFile.writeText(profiledProperties())
    }
}

val writeGenerationPerfSchema by tasks.registering(JavaExec::class) {
    description = "Writes the synthetic schema of 1,000 types and 20,000 fields into the copy of the sample."
    dependsOn(prepareGenerationPerf, tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.micronaut.graphql.tools.buildtools.SyntheticSchema")
    args(generationProjects.get().dir("generation-perf").file("src/main/resources/graphql/schema.graphqls").asFile.absolutePath)
}

val generationProfile by tasks.registering(Exec::class) {
    description = "Runs the gradle-profiler scenarios of the generation task."
    group = "verification"
    dependsOn(writeGenerationPerfSchema)
    inputs.dir(profilerDir).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.upToDateWhen { false }
    commandLine(profilerDir.file("run-generation.sh").asFile.absolutePath, providers.gradleProperty("gradleProfiler").getOrElse("gradle-profiler"),
        generationProjects.get().dir("generation-perf").asFile.absolutePath, generationOutput.get().asFile.absolutePath, profilerWarmups.get(),
        profilerIterations.get(), gradle.gradleVersion)
}

val generationPerf by tasks.registering(JavaExec::class) {
    description = "Prints the generation times (cold, warm, unchanged, one-field edit, unrelated edit) and fails when an outcome or a budget is not met."
    group = "verification"
    dependsOn(generationProfile)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.micronaut.graphql.tools.buildtools.GenerationPerf")
    args(generationOutput.get().asFile.absolutePath, profilerDir.file("generation-budget.properties").asFile.absolutePath,
        layout.buildDirectory.file("reports/generation-perf/report.md").get().asFile.absolutePath, profilerIterations.get(), gradle.gradleVersion)
}

// The standard test task stays out of `check`: the specs are slow, build real projects and need the network.
tasks.test {
    enabled = false
}

// The sample sources carry the header too; the standard targets cover src/ only.
extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension>("spotless") {
    format("samples") {
        target("samples/**/src/*/java/**/*.java", "samples/**/src/*/groovy/**/*.groovy", "samples/**/src/*/kotlin/**/*.kt")
        licenseHeaderFile(rootProject.file("config/spotless.license.java"), "package ")
    }
}

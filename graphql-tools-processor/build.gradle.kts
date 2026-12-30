import java.time.Duration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

plugins {
    id("io.micronaut.build.internal.graphql-tools-module")
}

dependencies {
    // the schema rules shared with the runtime (SchemaSources): the compile-time checks read the same files
    implementation(projects.micronautGraphqlToolsBinding)
    implementation(mnGraphql.graphql.java)
    // the visitor API: the processor path of a build brings its own copy
    compileOnly(mn.micronaut.core.processor)
    // the javac elements, for the one question that only they answer (JavacElements); loaded only under javac
    compileOnly(mn.micronaut.inject.java)
    // source-level Kotlin result types, loaded only under KSP
    compileOnly(mn.micronaut.inject.kotlin)
    compileOnly("com.google.devtools.ksp:symbol-processing-api:${pluginPin("com.google.devtools.ksp")}")

    testImplementation(projects.micronautGraphqlTools)
    // standard scalar mappings exercised by the binding corpus
    testRuntimeOnly(projects.micronautGraphqlToolsScalars)
    // the annotations of the client that the client visitor reads by name, and the metadata annotation it writes
    testImplementation(projects.micronautGraphqlToolsClient)
    // the type-level retry annotation that the client visitor reads by name (client-retry-mutation)
    testImplementation(mn.micronaut.retry)
    // the annotations of a polymorphic result type, which the client visitor reads by name
    testImplementation(mn.jackson.annotations)
    testImplementation(mnTest.micronaut.test.spock)
    testImplementation(mn.micronaut.inject.java)
    // JavaParser: compiles the sources of GraphQLToolsVisitorSpec and ParameterNamesSpec in memory
    testImplementation(mn.micronaut.inject.java.test)
    // the error cases of the binding corpus throw a ConstraintViolationException, which the library maps when the Jakarta Validation API is on the class path (#32); the violations are fakes, so the API is enough
    testImplementation("jakarta.validation:jakarta.validation-api")
    // the single-value return types of the binding corpus (#428)
    testImplementation(mnRxjava3.rxjava3)
    testImplementation(mnRxjava2.rxjava2)
    // the runtime converter registrars used when the corpus executes RxJava 3 and RxJava 2 single-value types
    testRuntimeOnly(mnRxjava3.micronaut.rxjava3)
    testRuntimeOnly(mnRxjava2.micronaut.rxjava2)
    // the corpus compiles Groovy cases in process, and Micronaut's AST transformation writes their bean definitions
    testImplementation(mn.micronaut.inject.groovy)
    // JsonOutput of the corpus runner: Groovy 5 ships it in its own module, which the Groovy 4 jar of the Gradle distribution used to bring
    testImplementation("org.apache.groovy:groovy-json")
    // the Kotlin side of the corpus compiles its cases in a batched TestKit build
    // TestKit without the Groovy 4 and JavaParser jars of the Gradle distribution: the Groovy 4 jar would shadow the Groovy 5 of the Micronaut
    // platform on this module's Groovy compile and test classpaths, and the older JavaParser (3.27.1) sorts before the one of Micronaut's
    // processor (3.28.2), whose `StaticJavaParser.parseJavadoc(String, boolean)` it lacks, so the in-process javac of the corpus died with a
    // NoSuchMethodError. The TestKit client needs neither (the builds it starts run on the distribution itself).
    testImplementation((gradleTestKit() as org.gradle.api.artifacts.FileCollectionDependency).files.filter {
        !it.name.startsWith("groovy") && !it.name.startsWith("javaparser")
    })
    // for reading the files of a test with Path.text
    testImplementation("org.apache.groovy:groovy-nio")
    // the client corpus exercises the property metadata produced by Micronaut Serialization
    testRuntimeOnly(mnSerde.micronaut.serde.processor)
    testRuntimeOnly(mnLogging.logback.classic)
    // the Kotlin cases of the corpus with a suspend resolver start up with the library's suspend support, which needs these
    testRuntimeOnly(mn.kotlin.stdlib)
    testRuntimeOnly(mn.kotlinx.coroutines.core)
}

// The binding corpus (#142): the cases are data under src/test/resources/corpus, read from the project directory.
// `-Pcorpus.update` (task corpusUpdate) rewrites the expected files instead of comparing; the diff is the review.
val corpusDir = layout.projectDirectory.dir("src/test/resources/corpus")
// The client corpus (#666): the cases of the client visitor, data under src/test/resources/client-corpus. `-Pclient.corpus.update`
// rewrites the expected files from the Java run instead of comparing; the diff is the review.
val clientCorpusDir = layout.projectDirectory.dir("src/test/resources/client-corpus")
tasks.withType<Test>().configureEach {
    // The generated gradle-api jar of TestKit carries META-INF/groovy-release-info.properties of the Groovy 4.0.33 that Gradle embeds. The jar
    // comes first on the class path, so Groovy reported 4.0.33 and Spock refused to compile the Groovy cases of the corpus. The Groovy
    // jars go first.
    doFirst {
        val original = classpath
        classpath = files(original.filter { it.name.startsWith("groovy") }, original.filter { !it.name.startsWith("groovy") })
    }
    inputs.files(corpusDir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("corpus")
    inputs.files(clientCorpusDir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("clientCorpus")
    systemProperty("client.corpus.dir", clientCorpusDir.asFile.absolutePath)
    if (project.hasProperty("client.corpus.update")) {
        systemProperty("client.corpus.update", "true")
    }
    // The corpus compiles its units in process and starts the application of each in a class loader of its own, in one JVM. Two
    // retentions used to keep every unit's loader (about 14 MB of metaspace and 6 MB of heap per unit), found with a heap dump:
    // - Groovy keeps its ClassInfo of a class in a java.lang.ClassValue, and a ClassValue stores the value in the Class it is asked
    //   about. The Groovy copy of a unit's loader asks about JDK classes (Integer, String), which live as long as the JVM, so their
    //   ClassValue maps held the ClassInfo of every unit (and through it the loader). Without ClassValue, Groovy keeps the ClassInfo in
    //   weak references.
    // - the JDK (the java.beans introspector cache, the method handle adapter caches) and Micronaut cache per class in soft
    //   references, and the JVM keeps a soft reference while the heap has room, however much metaspace it pins through the loader;
    //   a soft reference cleared at every collection lets the loaders go with the units.
    systemProperty("groovy.use.classvalue", "false")
    jvmArgs("-XX:SoftRefLRUPolicyMSPerMB=0")
    // the Kotlin batch is its own task (corpusKotlin): it needs the network and has its own budget
    systemProperty("corpus.dir", corpusDir.asFile.absolutePath)
    // the error reference page, whose example messages ErrorReferenceSpec compares with the startup of a corpus case
    val errorReference = rootProject.file("src/main/docs/guide/exceptions.adoc")
    inputs.file(errorReference).withPathSensitivity(PathSensitivity.NONE).withPropertyName("errorReference")
    systemProperty("guide.errors", errorReference.absolutePath)
    systemProperty("corpus.report", layout.buildDirectory.file("corpus/timings.txt").get().asFile.absolutePath)
    if (project.hasProperty("corpus.update")) {
        systemProperty("corpus.update", "true")
    }
    // `-Pcorpus.only=<regex>` runs only the cases whose name matches (for writing a case; not for CI)
    providers.gradleProperty("corpus.only").orNull?.let { systemProperty("corpus.only", it) }
    // the drift mutation tests (#89): a seed and a limit of mutants (0 is every mutant)
    providers.gradleProperty("mutation.seed").orNull?.let { systemProperty("mutation.seed", it) }
    providers.gradleProperty("mutation.limit").orNull?.let { systemProperty("mutation.limit", it) }
    systemProperty("mutation.report", layout.buildDirectory.file("corpus/mutations.txt").get().asFile.absolutePath)
}
// Every mutant of the corpus, not the sample that `test` runs (`-Pmutation.limit=0`): the nightly job.
tasks.register<Test>("corpusMutation") {
    description = "Runs every drift mutant of the binding corpus (-Pmutation.seed, -Pmutation.limit to narrow it)."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter.includeTestsMatching("*DriftMutationSpec")
    if (!project.hasProperty("mutation.limit")) {
        systemProperty("mutation.limit", "0")
    }
    // The full run has about 4,700 mutants and takes about 90 minutes on a CI runner, more than the 55 minutes that the convention
    // gives a test task. The canary job (drift-mutation) is longer than this by the setup and the report upload.
    timeout.set(Duration.ofMinutes(120))
    outputs.upToDateWhen { false }
}
tasks.register<Test>("clientCorpusUpdate") {
    description = "Rewrites the expected files of the client corpus from what the Java run of each case says; review the diff."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter.includeTestsMatching("io.micronaut.graphql.tools.corpus.ClientCorpusSpec")
    systemProperty("client.corpus.update", "true")
    outputs.upToDateWhen { false }
}
tasks.register<Test>("corpusUpdate") {
    description = "Rewrites the expected files of the binding corpus from what the binders say; review the diff."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter.includeTestsMatching("*BindingCorpusSpec*")
    systemProperty("corpus.update", "true")
    outputs.upToDateWhen { false }
}

// The corpus compiles every unit (a case in one language) in process. Its verdicts do not depend on the graphql-java leg
// (the floor and ceiling runs record the same verdicts as the default leg), so it runs on the default leg only, on JDK 21 and 25;
// the floor and ceiling legs run every other test of this module unchanged. CorpusRunnerSpec (the runner's own tests, 3 s) runs on every leg.
val corpusOnThisLeg = providers.gradleProperty("graphqlJavaLeg").orElse("default").get() == "default"
// A case compiles and starts in process, and the compilers keep their state in system properties and thread locals, so the cases of one
// JVM run one after the other. The binding corpus and the post-compile corpus are split into CorpusShards.COUNT classes each (the spec and
// its numbered subclasses, see CorpusShards), which Gradle runs in parallel forks of the task.
val corpusForks = 4
tasks.named<Test>("test") {
    exclude("**/KotlinCorpusSpec*")
    exclude("**/KotlinErrorReferenceSpec*")
    exclude("**/KotlinClientCorpusSpec*")
    exclude("**/PostCompileCorpusSpec*")
    // -Pcorpus.update rewrites the expected files (read, modify, write per case, and the language units of one case share them), so
    // the update run keeps one fork; the shards run in parallel only when the corpus compares.
    if (corpusOnThisLeg && !project.hasProperty("corpus.update")) {
        maxParallelForks = corpusForks
    }
    if (!corpusOnThisLeg && !project.hasProperty("client.corpus.update")) {
        // the positions of a syntax error come from the parser of graphql-java, which differs between releases
        exclude("**/ClientCorpusSpec*")
    }
    // -Pcorpus.skip=true (CI: the JDK 21 job) leaves the corpus family to the JDK 25 and JDK 17 jobs, which bracket it: the verdicts
    // do not depend on the JDK between them. Nothing is skipped without the property, so a local build runs everything.
    val corpusSkipped = providers.gradleProperty("corpus.skip").orNull == "true"
    if (corpusSkipped && !project.hasProperty("corpus.update") && !project.hasProperty("client.corpus.update")) {
        exclude("**/BindingCorpusSpec*")
        exclude("**/ClientCorpusSpec*")
        exclude("**/ErrorReferenceSpec*")
        exclude("**/DriftMutationSpec*")
    }
    if (!corpusOnThisLeg && !project.hasProperty("corpus.update")) {
        exclude("**/BindingCorpusSpec*")
        exclude("**/ErrorReferenceSpec*")
        exclude("**/DriftMutationSpec*")
        doFirst {
            logger.lifecycle("BindingCorpusSpec skipped: the binding corpus runs on the default graphql-java leg only (-PgraphqlJavaLeg=default).")
        }
    }
}
// The post-compile parity run recompiles every Java and Groovy corpus unit (a fresh compiler and class loader each), which is longer than
// the rest of `test` together. It is its own task, part of `check`, and runs in its own CI job on
// JDK 21 only (the verdicts do not depend on the JDK or the graphql-java leg); the jobs that run `check` or `build` pass
// `-x :micronaut-graphql-tools-processor:postCompileCorpusTest`.
tasks.register<Test>("postCompileCorpusTest") {
    description = "Recompiles every Java and Groovy corpus unit and compares the post-compile verification with the startup result."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter.includeTestsMatching("*PostCompileCorpusSpec*")
    maxParallelForks = corpusForks
    // -Pcorpus.post-compile.shard=<n>/<count>: one slice of the units (the CI job `post-compile corpus` runs two); CorpusSlice deals them
    providers.gradleProperty("corpus.post-compile.shard").orNull?.let { systemProperty("corpus.post-compile.shard", it) }
    if (!corpusOnThisLeg) {
        enabled = false
    }
}
tasks.named("check") {
    dependsOn("postCompileCorpusTest")
}
// The Kotlin corpus (#143): one batched Gradle TestKit build with the production toolchain, run on the checked and the unchecked
// variant of every case. Not part of `check` or `build`: it needs the network and builds real projects, so the CI job `kotlin corpus`
// runs it (-Pcorpus.kotlin.processor=kapt runs the same cases under kapt, in the canary workflow).
fun pluginPin(id: String): String =
    Regex("""id\("${Regex.escape(id)}"\) version "([^"]+)"""")
        .find(rootProject.file("build.gradle.kts").readText())?.groupValues?.get(1)
        ?: throw GradleException("The root build.gradle.kts has no version for the plugin $id")
tasks.register<Test>("corpusKotlin") {
    description = "Compiles the Kotlin cases of the binding corpus in one TestKit build (Kotlin, KSP2 or kapt) and judges them."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter.includeTestsMatching("*KotlinCorpusSpec")
    filter.includeTestsMatching("*KotlinErrorReferenceSpec")
    filter.includeTestsMatching("*KotlinClientCorpusSpec")
    systemProperty("corpus.kotlin.errors.dir", layout.buildDirectory.dir("corpus-kotlin-errors").get().asFile.absolutePath)
    systemProperty("corpus.kotlin.client.dir", layout.buildDirectory.dir("corpus-kotlin-client").get().asFile.absolutePath)
    systemProperty("corpus.gradle-user-home", gradle.gradleUserHomeDir.absolutePath)
    systemProperty("corpus.plugin-repositories", io.micronaut.graphql.tools.nestedbuild.NestedBuildProperties.pluginRepositoriesProperty())
    systemProperty("corpus.download-retry", io.micronaut.graphql.tools.nestedbuild.NestedBuildProperties.downloadRetryProperty(rootProject.file("gradle.properties").readText()))
    systemProperty("corpus.micronaut.platform", libs.versions.micronaut.platform.get())
    systemProperty("corpus.kotlin.version", pluginPin("org.jetbrains.kotlin.jvm"))
    systemProperty("corpus.ksp.version", pluginPin("com.google.devtools.ksp"))
    systemProperty("corpus.kotlin.dir", layout.buildDirectory.dir("corpus-kotlin").get().asFile.absolutePath)
    providers.gradleProperty("corpus.kotlin.processor").orNull?.let { systemProperty("corpus.kotlin.processor", it) }
    providers.gradleProperty("corpus.kotlin.budget-seconds").orNull?.let { systemProperty("corpus.kotlin.budget-seconds", it) }
    // -Pcorpus.kotlin.shard=<n>/<count>: one slice of the cases (the CI job `kotlin corpus` runs three); KotlinCorpusShard deals them
    providers.gradleProperty("corpus.kotlin.shard").orNull?.let { systemProperty("corpus.kotlin.shard", it) }
    outputs.upToDateWhen { false }
}

// ProcessorOptionsDocsSpec reads the options page next to this module behind Gradle's back, so it is a declared input.
tasks.named<Test>("test") {
    val repositoryRoot = rootProject.layout.projectDirectory
    systemProperty("docs.root", repositoryRoot.asFile.absolutePath)
    inputs.files(repositoryRoot.asFileTree.matching { include("src/main/docs/guide/compileTime/**") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("docsOptionsPage")
}

// RegistrationSpec opens the jar of this module: it holds the service file of the visitor and no other registration (#291).
tasks.named<Test>("test") {
    val jar = tasks.named<Jar>("jar")
    inputs.files(jar).withPropertyName("processorJar")
    systemProperty("processor.jar", jar.get().archiveFile.get().asFile.absolutePath)
}

// VisitorArchitectureSpec reads the sources of the visitor behind Gradle's back.
tasks.named<Test>("test") {
    val visitorSources = layout.projectDirectory.dir("src/main/java/io/micronaut/graphql/tools/visitor")
    systemProperty("visitor.sources", visitorSources.asFile.absolutePath)
    inputs.files(visitorSources.asFileTree).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("visitorSources")
}

// The processor runs inside a compiler and must never put the runtime on its path: the main classpaths hold no
// `graphql-tools` project and no `micronaut-graphql-tools` artifact. The test classpath may, for the dual-binder corpus.
// Read resolved components by their identifier: the core project's standardized path is `:micronaut-graphql-tools`, and its
// published artifact is `io.micronaut.graphql.tools:micronaut-graphql-tools`.
val checkNoRuntimeDependency by tasks.registering {
    description = "Fails when a main classpath of this module contains the graphql-tools runtime."
    group = "verification"
    val components = listOf("compileClasspath", "runtimeClasspath").map { name ->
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
    inputs.property("components", providers.provider { components.flatMap { it.get() } })
    doLast {
        val runtime = components.flatMap { it.get() }.filter {
            it == "project :micronaut-graphql-tools" || it == "io.micronaut.graphql.tools:micronaut-graphql-tools"
        }
        check(runtime.isEmpty()) { "graphql-tools-processor must not depend on the runtime, found: $runtime" }
    }
}
tasks.named("check") {
    dependsOn(checkNoRuntimeDependency)
}

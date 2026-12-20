/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.corpus

import groovy.transform.CompileStatic
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.gradle.testkit.runner.UnexpectedBuildFailure

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.regex.Matcher

/**
 * The Kotlin backend: one generated Gradle build with two subprojects per Kotlin case, compiled by Gradle TestKit
 * with the production toolchain (the Kotlin Gradle plugin and KSP2 of the versions the test suites use, Micronaut's
 * {@code micronaut-inject-kotlin} as the KSP processor), in one {@code --continue --parallel} run. {@code KotlinCompiler}
 * of micronaut-test is not used: it pins Kotlin 1.9 and KSP1, fails on JDK 25 and cannot pass KSP arguments.
 *
 * <p>The first call builds every case; each later call reads the outcome of its own subprojects. The unchecked subproject builds
 * what the {@link RuntimeBinder} starts: the visitor is on the processor path with {@code checks=false}, as a Java case compiles.
 * The checked subproject runs {@code kspKotlin} only, with the visitor and the schema of the case, and the
 * {@code e: [ksp] [code] coordinate} lines of that task are what the {@link VisitorCompileTimeBinder} parses. With
 * {@link Processor#KAPT} the same build applies kapt in place of KSP (the nightly run of the {@code lang:all} cases).</p>
 *
 * <p>The visitor is registered for the build in a directory of its own, not by the test resources of this module (which also
 * register a test visitor): the processor path is the module's classes, the binding module and graphql-java.</p>
 *
 * <p>The build needs the network (plugin portal, Maven Central) unless the Gradle user home it shares with the outer
 * build already holds the plugins and the processor.</p>
 */
@CompileStatic
final class KotlinBatchCompiler implements CheckedCaseCompiler {

    /** versions of the production toolchain: the test suites' Kotlin and KSP2, see {@code test-suite-kotlin} */
    static final String KOTLIN = System.getProperty('corpus.kotlin.version', '2.1.21')
    static final String KSP = System.getProperty('corpus.ksp.version', '2.1.21-2.0.2')
    static final String VISITOR_SERVICE = 'META-INF/services/io.micronaut.inject.visitor.TypeElementVisitor'
    /**
     * The `pluginManagement` block of a generated build: Maven Central before the plugin portal, because Gradle does not go on to the next
     * repository when the first one fails (HTTP 429/5xx, a refused connection, #1657). NestedBuildProperties in buildSrc owns the text and the
     * corpusKotlin task passes it as `corpus.plugin-repositories`; a run outside Gradle has none.
     */
    static final String PLUGIN_REPOSITORIES = System.getProperty('corpus.plugin-repositories', '').split(';').findAll { !it.isEmpty() }
            .collect { it + '\n' }.join()

    /**
     * gradle.properties lines that make the generated build wait out a Maven Central HTTP 429 as the root build does (its gradle.properties
     * is not read here, and the default is three attempts, 3 seconds in all). They are cut from the root gradle.properties by
     * NestedBuildProperties in buildSrc, and the corpusKotlin task passes them as `corpus.download-retry` (#1635, #1637); a run outside
     * Gradle has none.
     */
    static final String DOWNLOAD_RETRY = System.getProperty('corpus.download-retry', '').split(';').findAll { !it.isEmpty() }
            .collect { it + '\n' }.join()

    /**
     * The root build script of a generated batch: the plugins of the toolchain, and one KSP processing task at a time.
     *
     * <p>KSP2 runs every {@code kspKotlin} task of a build in the Gradle daemon, on a worker thread, and reuses one cached class
     * loader for all of them (the {@code IsolatedClassLoaderCache} build service of the KSP plugin, keyed by the KSP and processor
     * class path, which is the same in every case of a batch). The Kotlin Analysis API in that class loader is not safe for two
     * compilations at once. With {@code --parallel} and several hundred cases, a run lost the output of processing tasks that had
     * reported {@code Created 2 bean definitions} (nothing but {@code dummy} in {@code generated/ksp}, so the application had no
     * resolver bean), and the visitor saw too little of its case; a different set of 27 to 34 cases failed on every run (#638). With
     * one {@code kspKotlin} task at a time the same build lost nothing. Everything else of the build stays parallel
     * ({@code compileKotlin}, dependency resolution); the build service only holds back the next {@code kspKotlin}. KSP1 and kapt
     * (a worker process of its own) have no such class loader to share.</p>
     */
    static String rootBuildScript(String kotlin, String ksp) {
        return """\
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

plugins {
    id("org.jetbrains.kotlin.jvm") version "${kotlin}" apply false
    id("com.google.devtools.ksp") version "${ksp}" apply false
    id("org.jetbrains.kotlin.kapt") version "${kotlin}" apply false
}

abstract class KspSerial : BuildService<BuildServiceParameters.None>

val kspSerial = gradle.sharedServices.registerIfAbsent("kspSerial", KspSerial::class.java) {
    maxParallelUsages.set(1)
}

subprojects {
    tasks.matching { it.name == "kspKotlin" }.configureEach {
        usesService(kspSerial)
    }
}
"""
    }

    /** The resource that lists the external dependencies of a case build; the seed of the dependency cache reads the same file (#1654). */
    static final String DEPENDENCIES_RESOURCE = '/kotlin-corpus-dependencies.txt'

    /**
     * The external dependencies of a case build, as lines of its {@code dependencies { }} block: the lines of
     * {@link #DEPENDENCIES_RESOURCE} for {@code build} ({@code case} or {@code client}) and {@code processor}, indented.
     */
    static String dependencyLines(String build, Processor processor, String micronaut) {
        return dependencyLines(KotlinBatchCompiler.getResourceAsStream(DEPENDENCIES_RESOURCE).getText('UTF-8'), build, processor, micronaut)
    }

    static String dependencyLines(String text, String build, Processor processor, String micronaut) {
        List<String> otherProcessors = Processor.values().findAll { it != processor }.collect { it.configuration }
        List<String> lines = []
        text.eachLine { String raw ->
            Matcher line = (raw.trim() =~ /^(?:(case|client):\s*)?(.*)$/)
            line.find()
            String tag = line.group(1)
            String body = line.group(2)
            if (!body.empty && !body.startsWith('#') && (tag == null || tag == build) && !otherProcessors.any { body.startsWith(it + '(') }) {
                lines.add('    ' + body.replace('@micronaut@', micronaut))
            }
        }
        return lines.join('\n')
    }

    /** The annotation processing the build applies: what the case is judged under. */
    enum Processor {

        KSP('ksp', 'kspKotlin', 'ksp', 'com.google.devtools.ksp'),
        KAPT('kapt', 'kaptKotlin', 'kapt', 'org.jetbrains.kotlin.kapt')

        final String configuration
        final String task
        final String label
        final String plugin

        Processor(String configuration, String task, String label, String plugin) {
            this.configuration = configuration
            this.task = task
            this.label = label
            this.plugin = plugin
        }

        static Processor fromProperty() {
            return valueOf(System.getProperty('corpus.kotlin.processor', 'ksp').toUpperCase())
        }

    }

    private final Corpus corpus
    private final Path buildDir
    private final Processor processor
    private BuildResult result
    private Map<String, List<String>> output
    private Map<String, String> failures
    /** wall time of the Gradle build, in milliseconds, or -1 before it ran */
    long buildMillis = -1

    /** the regular expression for the names of the cases to build, or {@code null} for every Kotlin case */
    private final String only

    /** the slice of the covered cases that this build holds (the CI job {@code kotlin corpus} runs one slice per leg) */
    private final CorpusSlice shard

    KotlinBatchCompiler(Corpus corpus, Path buildDir, Processor processor = Processor.KSP, String only = CorpusFixtures.only(),
                        CorpusSlice shard = CorpusSlice.kotlin()) {
        this.only = only
        this.shard = shard
        this.corpus = corpus
        this.buildDir = buildDir
        this.processor = processor
    }

    @Override
    Language getLanguage() {
        return Language.KOTLIN
    }

    /**
     * The cases this backend builds: every case with Kotlin sources under KSP but the cases tagged {@code kapt:only} (a behavior of the
     * kapt stubs that KSP does not have), and the {@code lang:all} cases and the cases tagged {@code kapt:yes} or {@code kapt:only} under kapt
     * (the nightly run).
     */
    static boolean covers(Processor processor, CorpusCase corpusCase) {
        if (!corpusCase.languages().contains(Language.KOTLIN)) {
            return false
        }
        return processor == Processor.KSP ? !corpusCase.hasTag('kapt:only')
                : corpusCase.hasTag('lang:all') || corpusCase.hasTag('kapt:yes') || corpusCase.hasTag('kapt:only')
    }

    /**
     * The cases that a build of this backend holds: the covered ones that {@code only} names, cut to the slice of the CI leg. The build and
     * the spec that judges it ({@code KotlinCorpusSpec}) both read the cases from here, so a leg judges exactly what it built.
     */
    static List<CorpusCase> selectedCases(Corpus corpus, Processor processor, String only, CorpusSlice slice) {
        return slice.select(corpus.cases.findAll { covers(processor, it) && (only == null || it.name ==~ only) }) { CorpusCase c -> c.name }
    }

    /** Under kapt, {@code compile.kapt.txt} is what the case reports where the stubs hold less than KSP reads, when the case has it. */
    @Override
    String compileVerdictFile(CorpusCase corpusCase) {
        return processor == Processor.KAPT && corpusCase.hasBaseExpected('compile.kapt.txt') ? 'compile.kapt.txt' : 'compile.txt'
    }

    static String projectName(CorpusCase corpusCase) {
        return corpusCase.name.replace('/', '-')
    }

    /** The Kotlin module name of both subprojects of a case; an internal member compiles to {@code name$<module>} (#439). */
    static String moduleName(CorpusCase corpusCase) {
        return projectName(corpusCase)
    }

    static String checkedName(CorpusCase corpusCase) {
        return projectName(corpusCase) + '--checked'
    }

    /**
     * Builds the Gradle projects of all the cases, once. The first case does it otherwise, and the build (303 s of a CI runner that also
     * ran the build samples) would count as the run time of that one test against the limit of 5 minutes that stops a hung test.
     */
    synchronized void prepare() {
        if (result == null) {
            build()
        }
    }

    @Override
    synchronized CompiledCase compile(CorpusCase corpusCase, Path work) {
        if (result == null) {
            build()
        }
        String project = projectName(corpusCase)
        Path root = buildDir.resolve(project)
        List<String> compiled = corpusCase.mixedJavaSources().empty ? ['compileKotlin'] : ['compileKotlin', 'compileJava']
        boolean ok = compiled.every {
            result.task(":${project}:${it}")?.outcome in [TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE, TaskOutcome.FROM_CACHE]
        }
        if (!ok) {
            return new CompiledCase(false, root, [failures.getOrDefault(project, 'compileKotlin did not run or failed: ' + result.output.readLines().takeRight(20).join('\n'))])
        }
        List<Path> generated = ['build/classes/java/main', 'build/resources/main', 'build/generated/ksp/main/classes',
                                'build/generated/ksp/main/resources', 'build/tmp/kapt3/classes/main'].collect { root.resolve(it) }.findAll { Files.isDirectory(it) }
        return new CompiledCase(true, root.resolve('build/classes/kotlin/main'), [], generated)
    }

    /**
     * The messages of the visitor are the errors and warnings that the processing task of the checked subproject printed: each
     * starts with {@code e: [ksp]} or {@code w: [ksp]} (KSP) or is a javac diagnostic on a stub (kapt), and runs on over the
     * lines that follow it, up to the next message.
     */
    @Override
    synchronized CompiledCase compileChecked(CorpusCase corpusCase, Path work) {
        if (result == null) {
            build()
        }
        String project = checkedName(corpusCase)
        Path root = buildDir.resolve(project)
        List<String> lines = output.getOrDefault(project, [])
        List<String> errors = messages(lines, 'e')
        List<String> warnings = messages(lines, 'w')
        List<String> notes = messages(lines, 'i')
        TaskOutcome outcome = result.task(":${project}:${processor.task}")?.outcome
        boolean success = outcome in [TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE, TaskOutcome.FROM_CACHE]
        if (!success && errors.empty) {
            errors = [failures.getOrDefault(project, processor.task + ' did not run or failed')]
        }
        return new CompiledCase(success, root, errors, [], warnings, notes)
    }

    /** Groups the lines of a task into messages: a line with the prefix {@code <kind>: } starts one, an indented line continues it. */
    static List<String> messages(List<String> lines, String kind) {
        List<String> result = []
        StringBuilder current = null
        lines.each { String line ->
            Matcher start = (line =~ /^(?:([ewi]): (?:\[ksp\] )?|\S*\.java:\d+: (error|warning|Note): |(error|warning|Note): )(.*)$/)
            if (start.find()) {
                if (current != null) {
                    result.add(current.toString())
                    current = null
                }
                String tag = start.group(1) ?: (start.group(2) ?: start.group(3))
                if (tag == kind || (kind == 'e' && tag == 'error') || (kind == 'w' && tag == 'warning') || (kind == 'i' && tag == 'Note')) {
                    current = new StringBuilder(start.group(4))
                }
            } else if (current != null && line =~ /^\s+\S/) {
                current.append('\n').append(line)
            } else if (current != null) {
                result.add(current.toString())
                current = null
            }
        }
        if (current != null) {
            result.add(current.toString())
        }
        return result
    }

    /** Writes the build, runs it once for every Kotlin case, and records the outcome. */
    private void build() {
        buildDir.toFile().deleteDir()
        Files.createDirectories(buildDir)
        List<CorpusCase> cases = selectedCases(corpus, processor, only, shard)
        List<String> projects = cases.collectMany { it.processorAbsent() ? [projectName(it)] : [projectName(it), checkedName(it)] }
        // `a-b/c` and `a/b-c` would share the project `a-b-c`: refuse instead of mixing two cases
        Set<String> seen = new HashSet<>()
        projects.findAll { !seen.add(it) }.each {
            throw new IllegalStateException("two Kotlin cases map to the Gradle project '${it}': rename one of them".toString())
        }
        Files.writeString(buildDir.resolve('settings.gradle.kts'), KotlinBatchCompiler.PLUGIN_REPOSITORIES + """\
rootProject.name = "corpus-kotlin"
${projects.collect { "include(\"${it}\")" }.join('\n')}
""")
        Files.writeString(buildDir.resolve('build.gradle.kts'), rootBuildScript(KOTLIN, KSP))
        // kapt: a worker process of its own (the worker JVM arguments of each project are unique, see writeProject), so that the
        // options of one case cannot stay in the system properties of the next (javac copies a micronaut option there and the first
        // value stays)
        // the build runs every case in one daemon, whose default heap of 512 MiB runs out at about 80 cases
        Files.writeString(buildDir.resolve('gradle.properties'),
                'kapt.workers.isolation=process\norg.gradle.jvmargs=-Xmx2g -XX:MaxMetaspaceSize=1g\n' + DOWNLOAD_RETRY)
        Path registration = Files.createDirectories(buildDir.resolve('visitor-registration/META-INF/services'))
        Files.writeString(registration.resolve('io.micronaut.inject.visitor.TypeElementVisitor'), 'io.micronaut.graphql.tools.visitor.GraphQLToolsVisitor\n')
        List<String> visitorPath = visitorPath().collect { it.replace('\\', '/') } + [buildDir.resolve('visitor-registration').toString().replace('\\', '/')]
        String classpath = libraries().collect { "        \"${it.replace('\\', '/')}\"," }.join('\n')
        String path = visitorPath.collect { "        \"${it}\"," }.join('\n')
        cases.each { CorpusCase c ->
            writeProject(c, projectName(c), false, classpath, c.processorAbsent() ? '' : path)
            if (!c.processorAbsent()) {
                writeProject(c, checkedName(c), true, classpath, path)
            }
        }
        long start = System.nanoTime()
        List<String> tasks = cases.collectMany {
            // a module that mixes Java and Kotlin compiles its Java classes after Kotlin, and the startup needs them
            List<String> compile = [":${projectName(it)}:compileKotlin".toString()]
            if (!it.mixedJavaSources().empty) {
                compile.add(":${projectName(it)}:compileJava".toString())
            }
            it.processorAbsent() ? compile : compile + [":${checkedName(it)}:${processor.task}".toString()]
        }
        GradleRunner runner = GradleRunner.create()
                .withProjectDir(buildDir.toFile())
                .withArguments(['--continue', '--parallel', '--console=plain', '--stacktrace', '--info'] + tasks)
                .forwardOutput()
        String home = System.getProperty('corpus.gradle-user-home')
        if (home != null) {
            runner.withTestKitDir(new File(home))
        }
        try {
            result = runner.build()
        } catch (UnexpectedBuildFailure e) {
            result = e.buildResult
        }
        buildMillis = (System.nanoTime() - start).intdiv(1_000_000)
        List<String> lines = result.output.readLines()
        output = attribute(lines)
        failures = [:]
        projects.each { String project ->
            List<String> own = output.getOrDefault(project, [])
            List<String> errors = own.findAll { it.startsWith('e: ') }
            int failed = lines.findIndexOf { it.startsWith("Execution failed for task ':${project}:") }
            if (errors.empty && failed >= 0) {
                errors = lines.subList(failed, Math.min(lines.size(), failed + 6))
            }
            if (!errors.empty) {
                failures.put(project, errors.join('\n'))
            }
        }
    }

    /**
     * The plain console prints {@code > Task :<project>:<task>} when the output of another task starts, so the lines after a
     * header belong to its project, in a parallel build as well.
     */
    static Map<String, List<String>> attribute(List<String> lines) {
        Map<String, List<String>> byProject = [:]
        String project = null
        lines.each { String line ->
            Matcher header = (line =~ /^> Task :([^:\s]+):\S+/)
            if (header.find()) {
                project = header.group(1)
            } else if (line =~ /^(FAILURE|BUILD|\* Try|\* What went wrong|\* Exception)/) {
                project = null
            } else if (project != null) {
                byProject.computeIfAbsent(project) { new ArrayList<String>() }.add(line)
            }
        }
        return byProject
    }

    private void writeProject(CorpusCase c, String name, boolean checked, String classpath, String path) {
        Path project = Files.createDirectories(buildDir.resolve(name))
        Path sources = Files.createDirectories(project.resolve('src/main/kotlin'))
        c.sources(Language.KOTLIN).each { Path file ->
            Path target = sources.resolve(c.dir.resolve(Language.KOTLIN.dir).relativize(file).toString())
            Files.createDirectories(target.parent)
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING)
        }
        // a Java source in the kotlin/ directory is a Java class of a module that mixes both languages: KSP reads it as a source
        // declaration of its own origin, and javac compiles it after Kotlin
        Path kotlinRoot = c.dir.resolve(Language.KOTLIN.dir)
        c.mixedJavaSources().each { Path file ->
            Path target = project.resolve('src/main/java').resolve(kotlinRoot.relativize(file).toString())
            Files.createDirectories(target.parent)
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING)
        }
        String micronaut = System.getProperty('corpus.micronaut.platform', '5.2.10')
        // the unchecked build has the checks off and the schema of the case; the checked build has what the case asks for (CompileOptions).
        // Both options in every compile: under kapt, javac copies an option into the system properties of the compiler JVM and a
        // leftover value of another compilation can win over the argument
        Map<String, String> values = checked ? CompileOptions.of(c, project)
                : c.uncheckedWithoutSchema() ? new LinkedHashMap<String, String>()
                : [(CompileOptions.SCHEMA_DIRS): CompileOptions.of(c, project).get(CompileOptions.SCHEMA_DIRS)]
        values.putIfAbsent(CompileOptions.CHECKS, String.valueOf(checked))
        String prefixes = c.config[JavaCaseCompiler.ACCESSOR_PREFIXES_CONFIG]
        if (checked && prefixes != null) {
            values.put(JavaCaseCompiler.ACCESSOR_PREFIXES, prefixes)
        }
        String convention = c.config[JavaCaseCompiler.TYPE_CLASS_CONVENTION_CONFIG]
        if (checked && convention != null) {
            values.put(JavaCaseCompiler.TYPE_CLASS_CONVENTION, convention)
        }
        List<String> arguments = values.findAll { it.value != null }.collect { String key, String value ->
            "arg(\"${key}\", \"${value.replace('\\', '/')}\")".toString()
        }
        // Gradle reuses an idle worker process for the next task that asks for the same JVM arguments, so a kapt worker that served
        // one compilation also serves a later one, with the micronaut options of the first still in its system properties (javac
        // copies them there and the first value wins). A JVM argument of its own for every compilation gives each one a fresh process.
        String options = processor == Processor.KSP ? "ksp {\n    ${arguments.join('\n    ')}\n}" : """\
kapt {
    arguments {
        ${arguments.join('\n        ')}
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.internal.KaptWithoutKotlincTask>().configureEach {
    kaptProcessJvmArgs.add("-Dcorpus.kapt.worker=${name}")
}"""
        Files.writeString(project.resolve('build.gradle.kts'), """\
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("${processor.plugin}")
}

repositories {
    mavenCentral()
}

// Java and Kotlin target 25, the bytecode Micronaut 5 requires (as test-suite-kotlin does)
java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
        javaParameters.set(true)
        // the module name is part of the JVM name of an internal member (name\$module): both subprojects of a case use one name,
        // so that the checked compilation and the started application see the same method
        moduleName.set("${moduleName(c)}")
    }
}

dependencies {
    implementation(files(
${classpath}
    ))
${dependencyLines('case', processor, micronaut)}
${path.empty ? '' : "    ${processor.configuration}(files(\n${path}\n    ))\n"}}

${options}
""")
    }

    /** The jars and class directories of the library under test: this test JVM's class path without this module's own output, the Kotlin libraries and the test tooling (Gradle API, Groovy, Spock, JUnit). */
    static List<String> libraries() {
        return System.getProperty('java.class.path').split(File.pathSeparator).findAll {
            // the Kotlin libraries come from the plugin's own version, never from the test class path (it may hold a newer
            // stdlib than the compiler of the build can read)
            String name = new File(it).name
            !it.contains('graphql-tools-processor/build') && !it.contains('generated-gradle-jars') &&
                    !['kotlin-', 'kotlinx-', 'gradle-', 'groovy', 'spock-', 'junit', 'opentest4j', 'byte-buddy', 'objenesis']
                            .any { prefix -> name.startsWith(prefix) }
        }.toList()
    }

    /** The visitor and its processor runtime dependencies besides the processor API: this module, binding, graphql-java and Serde API. */
    static List<String> visitorPath() {
        return System.getProperty('java.class.path').split(File.pathSeparator).findAll {
            String name = new File(it).name
            (it.contains('graphql-tools-processor/build/classes/java/main')) ||
                    it.contains('graphql-tools-binding/build/') || name.startsWith('micronaut-graphql-tools-binding') ||
                    ['graphql-java-2', 'java-dataloader', 'reactive-streams', 'slf4j-api', 'micronaut-serde-api']
                            .any { prefix -> name.startsWith(prefix) }
        }.toList()
    }

}

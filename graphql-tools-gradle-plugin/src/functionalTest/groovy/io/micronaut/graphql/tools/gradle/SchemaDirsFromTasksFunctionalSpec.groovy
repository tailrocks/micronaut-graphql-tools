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
package io.micronaut.graphql.tools.gradle

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.gradle.testkit.runner.UnexpectedBuildSuccess

import java.nio.file.Files

/**
 * Schema and operation directories that another task writes: a mapped output of that task, which does not exist and cannot be read
 * before the task has run. The producer is named so that Gradle would run the path checks first if nothing ordered them.
 */
class SchemaDirsFromTasksFunctionalSpec extends PluginFunctionalSpec {

    private static final String PROCESSOR = 'io.micronaut.graphql.tools:micronaut-graphql-tools-processor'

    private static final String SCHEMA_OUTPUT = 'writeSchema.flatMap { it.out.map { directory -> directory.dir("graphql") } }'
    private static final String OPERATION_OUTPUT = 'writeSchema.flatMap { it.out.map { directory -> directory.dir("operations") } }'

    private static final String PRODUCER = '''
abstract class WriteSchema : DefaultTask() {
    @get:Input abstract val field: Property<String>
    @get:OutputDirectory abstract val out: DirectoryProperty
    @TaskAction fun write() {
        out.file("graphql/schema.graphqls").get().asFile.apply { parentFile.mkdirs(); writeText("type Query { ${field.get()}: String }") }
        out.file("operations/Get.graphql").get().asFile.apply { parentFile.mkdirs(); writeText("query Get { ${field.get()} }") }
    }
}
val writeSchema = tasks.register<WriteSchema>("writeSchema") {
    field.set(providers.gradleProperty("field").orElse("first"))
    out.set(layout.buildDirectory.dir("written"))
}
'''

    private String withProducer(String build) {
        int repositories = build.indexOf('repositories {')
        build.substring(0, repositories) + PRODUCER + build.substring(repositories)
    }

    private String generated() {
        def text = new StringBuilder()
        project.resolve('build/generated/sources/graphqlTools/main').toFile().eachFileRecurse { if (it.isFile()) text << it.text }
        text.toString()
    }

    private static TaskOutcome generation(BuildResult result) {
        outcome(result, ':generateGraphQL')
    }

    def "#setup from the output of a task generates, stays up to date and follows the producer, with the configuration cache #cache on Gradle #gradle"() {
        given:
        settings()
        if (setup == 'client operations') {
            schema('type Query { first: String second: String }')
        }
        write('build.gradle.kts', withProducer(kotlinBuild(extension)))
        def arguments = ['generateGraphQL'] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])

        when:
        def first = build(gradle, *arguments)
        def second = build(gradle, *arguments)

        then:
        generation(first) == TaskOutcome.SUCCESS
        ranBefore(first, ':writeSchema', ':generateGraphQL')
        generation(second) == TaskOutcome.UP_TO_DATE
        generated().contains('first')
        !cacheProblems(first)
        !cacheProblems(second)
        cache == 'off' || second.output.contains('Reusing configuration cache')

        when:
        def changed = build(gradle, *(arguments + '-Pfield=second'))

        then:
        generation(changed) == TaskOutcome.SUCCESS
        generated().contains('second')

        where:
        [gradle, cache, testCase] << [GRADLE_VERSIONS, ['off', 'on'], [
                ['a schema directory of the spec', "codegen { packageName = \"example\"; schemaDirs.from($SCHEMA_OUTPUT) }"],
                ['a schema directory of the extension', "schemaDirs.from($SCHEMA_OUTPUT)\n codegen { packageName = \"example\" }"],
                ['a client schema directory', "codegen { mode = Mode.CLIENT; packageName = \"example\"; schemaDirs.from($SCHEMA_OUTPUT)\n client { operations { dirs.from($OPERATION_OUTPUT) } } }"],
                ['client operations', "codegen { mode = Mode.CLIENT; packageName = \"example\"; client { operations { dirs.from($OPERATION_OUTPUT) } } }"]]].combinations()
        setup = testCase[0]
        extension = testCase[1]
    }

    def "an edit of a schema file alone runs the KSP check again, with the configuration cache #cache"() {
        given:
        settings()
        schema()
        def stub = stubProcessorRepository(project.resolve('stub'))
        def kotlin = System.getProperty('plugin.kotlin')
        write('src/main/kotlin/B.kt', 'class B')
        write('gradle.properties', project.resolve('gradle.properties').toFile().text + 'kotlin.jvm.target.validation.mode=warning\n')
        write('build.gradle.kts', kotlinBuild('codegen { enabled = false }', "id(\"org.jetbrains.kotlin.jvm\") version \"$kotlin\"\n id(\"com.google.devtools.ksp\") version \"${System.getProperty('plugin.ksp')}\"")
                .replace('mavenCentral()', "mavenCentral()\n maven { url = uri(\"$stub\") }")
                .replace('filter { includeGroup("io.micronaut.graphql.tools") }', 'filter { includeModule("io.micronaut.graphql.tools", "micronaut-graphql-tools-codegen") }')
                + "\ndependencies { ${platform('ksp')}\n ksp(\"io.micronaut:micronaut-inject-kotlin\")\n ksp(\"$PROCESSOR:$VERSION\") }\n")
        def arguments = ['kspKotlin'] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])

        when:
        build(CURRENT, *arguments)
        def unchanged = build(CURRENT, *arguments)
        schema(SCHEMA + 'type Extra { id: ID! }\n')
        def edited = build(CURRENT, *arguments)

        then:
        outcome(unchanged, ':kspKotlin') == TaskOutcome.UP_TO_DATE
        outcome(edited, ':kspKotlin') == TaskOutcome.SUCCESS

        where:
        cache << ['off', 'on']
    }

    def "a spec builds while the schema of another spec comes from a task that does not run, with the configuration cache #cache"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', withProducer(kotlinBuild("codegen { packageName = \"example\" }\n codegen(\"other\") { packageName = \"example.other\"; schemaDirs.from($SCHEMA_OUTPUT) }")))
        def arguments = cache == 'on' ? [CONFIGURATION_CACHE] : []

        when:
        def one = build(CURRENT, *(['generateGraphQL'] + arguments))
        def all = build(CURRENT, *(['processResources'] + arguments))

        then:
        outcome(one, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(one, ':writeSchema') == null
        outcome(all, ':generateOtherGraphQL') == TaskOutcome.SUCCESS
        !cacheProblems(one)
        !cacheProblems(all)

        where:
        cache << ['off', 'on']
    }

    def "the #compiler compiler gets a schema directory from the output of a task, with the configuration cache #cache on Gradle #gradle"() {
        given:
        settings()
        schema()
        def stub = stubProcessorRepository(project.resolve('stub'))
        def plugins = [
                javac : 'java',
                groovy: 'groovy',
                KSP   : "id(\"org.jetbrains.kotlin.jvm\") version \"$kotlin\"\n id(\"com.google.devtools.ksp\") version \"${System.getProperty('plugin.ksp')}\"",
                kapt  : "id(\"org.jetbrains.kotlin.jvm\") version \"$kotlin\"\n id(\"org.jetbrains.kotlin.kapt\") version \"$kotlin\""][compiler]
        def configuration = [javac: 'annotationProcessor', groovy: 'compileOnly', KSP: 'ksp', kapt: 'kapt'][compiler]
        def extra = [javac : '',
                     groovy: "implementation(\"org.apache.groovy:groovy:${System.getProperty('plugin.groovy')}\")",
                     KSP   : "${platform('ksp')}\n ksp(\"io.micronaut:micronaut-inject-kotlin\")",
                     kapt  : "${platform('kapt')}\n kapt(\"io.micronaut:micronaut-inject-java\")"][compiler]
        def arguments = [
                javac : 'compilerArgumentProviders.flatMap { it.asArguments() }',
                groovy: 'forkOptions.jvmArgumentProviders.flatMap { it.asArguments() }',
                KSP   : '',
                kapt  : ''][compiler]
        def report = [
                javac : "tasks.named<JavaCompile>(\"compileJava\") { doLast { println(\"ARGS=\" + (this as JavaCompile).options.$arguments) } }",
                groovy: "tasks.named<GroovyCompile>(\"compileGroovy\") { doLast { println(\"ARGS=\" + (this as GroovyCompile).options.$arguments) } }",
                KSP   : '''tasks.matching { it.name == "kspKotlin" }.configureEach {
    doLast {
        val config = javaClass.getMethod("getKspConfig").invoke(this)
        println("ARGS=" + (config.javaClass.getMethod("getProcessorOptions").invoke(config) as org.gradle.api.provider.Provider<*>).get())
    }
}''',
                kapt  : '''tasks.matching { it.name == "kaptKotlin" || it.name == "kaptTestKotlin" }.configureEach {
    doLast {
        val providers = javaClass.getMethod("getAnnotationProcessorOptionProviders").invoke(this) as List<*>
        println("ARGS " + name + "=" + providers.flatMap { p -> (p as List<*>).flatMap { (it as org.gradle.process.CommandLineArgumentProvider).asArguments() } })
    }
}'''][compiler]
        write('src/main/java/A.java', 'class A { }')
        write('src/main/kotlin/B.kt', 'class B')
        write('src/test/kotlin/C.kt', 'class C')
        write('src/main/groovy/D.groovy', 'class D { }')
        write('gradle.properties', project.resolve('gradle.properties').toFile().text + 'kotlin.jvm.target.validation.mode=warning\n')
        write('build.gradle.kts', withProducer(kotlinBuild("codegen { enabled = false; schemaDirs.from($SCHEMA_OUTPUT) }", plugins))
                .replace('mavenCentral()', "mavenCentral()\n maven { url = uri(\"$stub\") }")
                .replace('filter { includeGroup("io.micronaut.graphql.tools") }', 'filter { includeModule("io.micronaut.graphql.tools", "micronaut-graphql-tools-codegen") }')
                + "\ndependencies {\n $extra\n $configuration(\"$PROCESSOR:$VERSION\")\n}\n$report\n")
        def task = [javac: 'compileJava', groovy: 'compileGroovy', KSP: 'kspKotlin', kapt: 'kaptTestKotlin'][compiler]

        when:
        def first = build(gradle, *([task] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])))

        then:
        ranBefore(first, ':writeSchema', ":$task")
        !cacheProblems(first)
        first.output.readLines().findAll { it.startsWith('ARGS') }.every { it.contains('build/written/graphql') }
        first.output.contains('ARGS')
        compiler != 'kapt' || ['ARGS kaptKotlin=', 'ARGS kaptTestKotlin='].every { first.output.contains(it) }

        when:
        def second = build(gradle, *([task] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])))

        then:
        outcome(second, ":$task") == TaskOutcome.UP_TO_DATE

        when:
        def changed = build(gradle, *([task, '-Pfield=second'] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])))

        then:
        outcome(changed, ":$task") == TaskOutcome.SUCCESS

        where:
        // kapt also runs on the oldest Gradle, which restores the options of its task from the configuration cache differently
        [compiler, cache, gradle, kotlin] << [['javac', 'groovy', 'KSP', 'kapt'], ['off', 'on'], [CURRENT], [System.getProperty('plugin.kotlin')]].combinations() +
                [['kapt', 'on', LOWEST, System.getProperty('plugin.kotlin')]]
    }

    /** The result of a build that should fail, also when it does not, so that the files can be looked at first. */
    private BuildResult attempt(String... arguments) {
        try {
            return buildAndFail(CURRENT, arguments)
        } catch (UnexpectedBuildSuccess success) {
            return success.buildResult
        }
    }

    def "#directories are kept when an output of another spec is set to the static one, with the configuration cache #cache"() {
        given:
        settings()
        schema()
        write('shared/kept.graphqls', 'type Query { kept: String }')
        write('build.gradle.kts', withProducer(kotlinBuild(extension.replace('OUTPUT', output))))
        def arguments = ['generateGraphQL'] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])

        when:
        def result = attempt(*arguments)

        then:
        exists('shared/kept.graphqls')
        outcome(result, ':writeSchema') == null
        // A combination cannot be read before its task ran: the path check does not know the directory, and the files are kept
        directories == 'combined schema directories' && cache == 'off' ? result.output.contains('They are kept:')
                : result.output.contains('BUILD FAILED') && result.output.contains("of the spec 'main'")

        where:
        [cache, testCase, outputProperty] << [['off', 'on'], [
                ['schema directories of a spec', "codegen { packageName = \"example\"; schemaDirs.from(\"src/main/resources/graphql\"); OUTPUT }\n codegen(\"other\") { packageName = \"example.other\"; schemaDirs.from(\"shared\", $SCHEMA_OUTPUT) }"],
                ['schema directories of the extension', "schemaDirs.from(\"shared\", $SCHEMA_OUTPUT)\n codegen { packageName = \"example\"; schemaDirs.from(\"src/main/resources/graphql\"); OUTPUT }\n codegen(\"other\") { packageName = \"example.other\" }"],
                ['nested schema directories', "codegen { packageName = \"example\"; schemaDirs.from(\"src/main/resources/graphql\"); OUTPUT }\n codegen(\"other\") { packageName = \"example.other\"; schemaDirs.from(listOf(files(\"shared\", $SCHEMA_OUTPUT))) }"],
                ['combined schema directories', "codegen { packageName = \"example\"; schemaDirs.from(\"src/main/resources/graphql\"); OUTPUT }\n codegen(\"other\") { packageName = \"example.other\"; schemaDirs.from(files(\"shared\").plus(files($SCHEMA_OUTPUT))) }"],
                ['operation directories', "codegen { packageName = \"example\"; schemaDirs.from(\"src/main/resources/graphql\"); OUTPUT }\n codegen(\"other\") { mode = Mode.CLIENT; packageName = \"example.other\"; client { operations { dirs.from(\"shared\", $OPERATION_OUTPUT) } } }"]],
                ['outputDirectory', 'resourcesDirectory']].combinations()
        directories = testCase[0]
        extension = testCase[1]
        output = "$outputProperty = layout.projectDirectory.dir(\"shared\")"
    }

    def "a static schema directory next to one from a task is kept when an output of the same spec is set to it, with the configuration cache #cache"() {
        given:
        settings()
        write('shared/kept.graphqls', 'type Query { kept: String }')
        write('build.gradle.kts', withProducer(kotlinBuild(
                "codegen { packageName = \"example\"; schemaDirs.from(\"shared\", $SCHEMA_OUTPUT); outputDirectory = layout.projectDirectory.dir(\"shared\") }")))
        def arguments = ['generateGraphQL'] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])

        when:
        def result = attempt(*arguments)

        then:
        exists('shared/kept.graphqls')
        result.output.contains('BUILD FAILED')
        result.output.contains("The output directory of the spec 'main' (shared)")

        where:
        cache << ['off', 'on']
    }

    def "a schema file below META-INF is kept when the resources directory of another spec is set to its directory"() {
        given:
        settings()
        schema()
        write('shared/META-INF/graphql/kept.graphqls', 'type Query { kept: String }')
        write('build.gradle.kts', withProducer(kotlinBuild("codegen { packageName = \"example\"; schemaDirs.from(\"src/main/resources/graphql\"); resourcesDirectory = layout.projectDirectory.dir(\"shared\") }\n codegen(\"other\") { packageName = \"example.other\"; schemaDirs.from(files(\"shared\").plus(files($SCHEMA_OUTPUT))) }")))

        when:
        attempt('generateGraphQL')

        then:
        exists('shared/META-INF/graphql/kept.graphqls')
    }

    def "#file in the output directory is kept and named in one warning, with the configuration cache #cache"() {
        given:
        settings()
        schema()
        write('kept/' + file, 'mine')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; outputDirectory = layout.projectDirectory.dir("kept") }'))
        def arguments = ['generateGraphQL'] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])

        when:
        def result = attempt(*arguments)

        then:
        exists('kept/' + file)
        generation(result) == TaskOutcome.SUCCESS
        result.output.count('They are kept:') == 1
        result.output.contains('They are kept: ' + file)

        where:
        [file, cache] << [['.gitkeep', 'notes/README.md'], ['off', 'on']].combinations()
    }

    def "a second generator in the same directory keeps its file and both builds succeed"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; outputDirectory = layout.buildDirectory.dir("generated/all") }') + '\n' +
                'val api = layout.buildDirectory.file("generated/all/api.json")\n' +
                'tasks.register("writeApi") { dependsOn("generateGraphQL"); outputs.file(api); doLast { api.get().asFile.writeText("{}") } }\n')
        build(CURRENT, 'writeApi')

        when:
        def result = attempt('writeApi')

        then:
        exists('build/generated/all/api.json')
        result.output.contains('BUILD SUCCESSFUL')
    }

    def "the sources and resources of types that are gone are deleted, also those of an earlier version of the plugin"() {
        given:
        settings()
        schema(SCHEMA + 'type Extra { id: ID! }\n')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; outputDirectory = layout.projectDirectory.dir("generated"); resourcesDirectory = layout.projectDirectory.dir("generated-resources") }'))
        build(CURRENT, 'generateGraphQL')
        def stale = ['generated/old/Gone.java', 'generated/old/Gone.kt', 'generated/old/Gone.groovy',
                     'generated-resources/META-INF/micronaut-graphql-tools/binding-index/old.expected']
        stale.each { write(it, 'stale') }
        write('generated/.DS_Store', 'x')
        def extra = Files.walk(project.resolve('generated')).withCloseable { paths -> paths.filter { it.fileName.toString() == 'Extra.java' }.findFirst().get() }

        when:
        schema()
        def result = build(CURRENT, 'generateGraphQL')

        then:
        generation(result) == TaskOutcome.SUCCESS
        !Files.exists(extra)
        stale.every { !exists(it) }
        !exists('generated/old')
        exists('generated/.DS_Store')
        !result.output.contains('They are kept:')
    }

    def "a symbolic link in the output directory is removed and its target is not touched"() {
        given:
        settings()
        schema()
        write('elsewhere/Hand.java', 'class Hand { }')
        write('other/Hand.java', 'class Hand { }')
        Files.createDirectories(project.resolve('generated'))
        Files.createSymbolicLink(project.resolve('generated/linked'), project.resolve('elsewhere'))
        Files.createSymbolicLink(project.resolve('linked-output'), project.resolve('other'))
        write('build.gradle.kts', kotlinBuild("codegen { packageName = \"example\"; outputDirectory = layout.projectDirectory.dir(\"$output\") }"))

        when:
        build(CURRENT, 'generateGraphQL')

        then:
        exists('elsewhere/Hand.java')
        exists('other/Hand.java')

        where:
        output << ['generated', 'linked-output']
    }
}

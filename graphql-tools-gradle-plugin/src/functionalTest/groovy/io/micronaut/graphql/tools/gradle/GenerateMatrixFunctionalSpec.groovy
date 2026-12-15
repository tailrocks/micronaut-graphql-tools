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
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Collectors

/**
 * The incrementality matrix of the generation task, on the lowest and the current Gradle: an unchanged build is up to date, a clean
 * build restores the generation from the build cache, the configuration cache is stored and reused with no violation, an unrelated
 * edit leaves the generator alone and rewrites one class file, an edit of the schema or of an option regenerates, and the output of a
 * schema file or type that is gone is removed with its class files. The language scenarios run for a Java, a Kotlin (KSP and kapt) and
 * a Groovy project, the module scenarios for a build that generates in one project and compiles against the result in another.
 * Each scenario builds a project of its own with a build cache of its own, so the outcomes do not depend on the order of the scenarios,
 * and the task {@code functionalTest} runs them one at a time, so the TestKit user home is never used by two builds at once.
 */
class GenerateMatrixFunctionalSpec extends LanguageProjectsFunctionalSpec {

    private static final List<String> LANGUAGES = ['java', 'kotlin-ksp', 'kotlin-kapt', 'groovy']
    private static final String GENERATED_BOOK = 'build/generated/sources/graphqlTools/main/example/model/Book.java'
    private static final String GENRE = '\nenum Genre {\n  FANTASY\n  HORROR\n}\n'
    private static final String CONFIGURATION_CACHE = '--configuration-cache'
    private static final List<String> CACHE_PROBLEMS = ['problem was found', 'problems were found', 'Configuration cache problems']

    private static final Map<String, List<String>> COMPILE_TASKS = [
            'java'       : [':compileJava'],
            'kotlin-ksp' : [':kspKotlin', ':compileKotlin', ':compileJava'],
            'kotlin-kapt': [':kaptGenerateStubsKotlin', ':kaptKotlin', ':compileKotlin', ':compileJava'],
            'groovy'     : [':compileGroovy', ':compileJava']]
    private static final Map<String, String> OWN_COMPILE = [
            'java': ':compileJava', 'kotlin-ksp': ':compileKotlin', 'kotlin-kapt': ':compileKotlin', 'groovy': ':compileGroovy']
    private static final Map<String, String> APP_SOURCE = [
            'java'       : 'src/main/java/example/App.java',
            'kotlin-ksp' : 'src/main/kotlin/example/App.kt',
            'kotlin-kapt': 'src/main/kotlin/example/App.kt',
            'groovy'     : 'src/main/groovy/example/App.groovy']

    private void languageProject(String language) {
        switch (language) {
            case 'java':
                javaProject()
                break
            case 'kotlin-ksp':
                kotlinProject('id("com.google.devtools.ksp") version "' + System.getProperty('plugin.ksp') + '"',
                        platform('ksp') + '\nksp("io.micronaut:micronaut-inject-kotlin")')
                break
            case 'kotlin-kapt':
                kotlinProject('id("org.jetbrains.kotlin.kapt") version "' + System.getProperty('plugin.kotlin') + '"',
                        platform('kapt') + '\nkapt("io.micronaut:micronaut-inject-java")')
                break
            default:
                groovyProject()
        }
    }

    private void plainProject(String schemaText = SCHEMA, String extension = 'codegen { packageName = "example" }') {
        settings()
        schema(schemaText)
        write('build.gradle.kts', plainBuild(extension))
    }

    private String plainBuild(String extension = 'codegen { packageName = "example" }') {
        kotlinBuild(extension) + dependencies('implementation')
    }

    private String dependencies(String configuration) {
        """
            dependencies {
                ${platform(configuration)}
                $configuration("io.micronaut:micronaut-core")
            }
        """.stripIndent()
    }

    private static TaskOutcome outcome(BuildResult result, String path) {
        result.task(path)?.outcome
    }

    private static List<TaskOutcome> outcomes(BuildResult result, List<String> paths) {
        paths.collect { outcome(result, it) }
    }

    private static boolean cacheProblems(BuildResult result) {
        CACHE_PROBLEMS.any { result.output.contains(it) }
    }

    private Map<String, Long> classTimes() {
        Path root = project.resolve('build/classes')
        if (!Files.exists(root)) {
            return [:]
        }
        Files.walk(root).withCloseable { stream ->
            stream.filter { it.toString().endsWith('.class') }.collect(Collectors.toMap(
                    { root.relativize(it).toString() }, { Files.getLastModifiedTime(it).toMillis() }))
        }
    }

    private void edit(String path, String from, String to) {
        def file = project.resolve(path)
        def text = Files.readString(file)
        assert text.contains(from)
        Files.writeString(file, text.replace(from, to))
    }

    @Unroll
    def "an unchanged build is UP-TO-DATE for #language on Gradle #gradle"() {
        given:
        languageProject(language)

        when:
        def first = build(gradle, 'classes')
        def second = build(gradle, 'classes')

        then:
        outcome(first, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(second, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        outcomes(second, COMPILE_TASKS[language]).every { it == TaskOutcome.UP_TO_DATE }

        where:
        [gradle, language] << [GRADLE_VERSIONS, LANGUAGES].combinations()
    }

    @Unroll
    def "a clean build restores the generation from the build cache for #language on Gradle #gradle"() {
        given:
        languageProject(language)
        build(gradle, 'classes')

        when:
        def restored = build(gradle, 'clean', 'classes')

        then:
        outcome(restored, ':generateGraphQL') == TaskOutcome.FROM_CACHE
        exists('build/generated/sources/graphqlTools/main/example/model/Book.java')
        exists('build/generated/sources/graphqlTools/main/example/model/SearchResult.java')

        where:
        [gradle, language] << [GRADLE_VERSIONS, LANGUAGES].combinations()
    }

    @Unroll
    def "the configuration cache is stored, then reused, with no violation for #language on Gradle #gradle"() {
        given:
        languageProject(language)

        when:
        def stored = build(gradle, CONFIGURATION_CACHE, 'classes')
        def reused = build(gradle, CONFIGURATION_CACHE, 'classes')
        write('src/main/resources/graphql/schema.graphqls', MODEL_SCHEMA.replace('FANTASY\n', 'FANTASY\n  HORROR\n'))
        def edited = build(gradle, CONFIGURATION_CACHE, 'classes')
        build(gradle, 'clean')
        def restored = build(gradle, CONFIGURATION_CACHE, 'classes')

        then:
        stored.output.contains('Configuration cache entry stored.')
        outcome(stored, ':generateGraphQL') == TaskOutcome.SUCCESS
        !cacheProblems(stored)
        reused.output.contains('Reusing configuration cache.')
        outcome(reused, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        !cacheProblems(reused)
        edited.output.contains('Reusing configuration cache.')
        outcome(edited, ':generateGraphQL') == TaskOutcome.SUCCESS
        restored.output.contains('Reusing configuration cache.')
        outcome(restored, ':generateGraphQL') == TaskOutcome.FROM_CACHE

        where:
        [gradle, language] << [GRADLE_VERSIONS, LANGUAGES].combinations()
    }

    @Unroll
    def "an edit of an unrelated source does not run the generator for #language on Gradle #gradle"() {
        given:
        languageProject(language)
        build(gradle, 'classes')
        edit(APP_SOURCE[language], 'Title', 'Edited')

        when:
        def result = build(gradle, 'classes')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(result, OWN_COMPILE[language]) == TaskOutcome.SUCCESS

        where:
        [gradle, language] << [GRADLE_VERSIONS, LANGUAGES].combinations()
    }

    @Unroll
    def "a one-line edit of an unrelated Java file rewrites one class file and leaves the generator alone on Gradle #gradle"() {
        given:
        plainProject()
        write('src/main/java/example/App.java', 'package example;\n\npublic class App {\n    public static example.model.Book book() {\n' +
                '        return new example.model.Book("1", "Title");\n    }\n}\n')
        write('src/main/java/example/Unrelated.java', 'package example;\n\npublic class Unrelated {\n    public static int value() {\n        return 1;\n    }\n}\n')
        build(gradle, 'classes')
        def before = classTimes()
        edit('src/main/java/example/Unrelated.java', 'return 1;', 'return 2;')

        when:
        def result = build(gradle, 'classes')
        def after = classTimes()
        def rewritten = after.findAll { name, time -> before[name] != time }.keySet()

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(result, ':compileJava') == TaskOutcome.SUCCESS
        before.keySet().containsAll(['java/main/example/App.class', 'java/main/example/Unrelated.class', 'java/main/example/model/Book.class'])
        after.keySet() == before.keySet()
        rewritten == ['java/main/example/Unrelated.class'] as Set

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a removed schema file deletes the generated sources and classes of its types on Gradle #gradle"() {
        given:
        plainProject()
        schema(GENRE, 'src/main/resources/graphql/genre.graphqls')
        build(gradle, 'classes')
        assert exists('build/generated/sources/graphqlTools/main/example/model/Genre.java')
        assert exists('build/classes/java/main/example/model/Genre.class')
        Files.delete(project.resolve('src/main/resources/graphql/genre.graphqls'))

        when:
        def result = build(gradle, 'classes')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        exists(GENERATED_BOOK)
        !exists('build/generated/sources/graphqlTools/main/example/model/Genre.java')
        !exists('build/classes/java/main/example/model/Genre.class')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a removed type deletes its generated source and class on Gradle #gradle"() {
        given:
        plainProject(SCHEMA + GENRE)
        build(gradle, 'classes')
        assert exists('build/classes/java/main/example/model/Genre.class')
        schema()

        when:
        def result = build(gradle, 'classes')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        exists(GENERATED_BOOK)
        !exists('build/generated/sources/graphqlTools/main/example/model/Genre.java')
        !exists('build/classes/java/main/example/model/Genre.class')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a type that a schema edit renamed leaves only the new generated source and class on Gradle #gradle"() {
        given:
        plainProject()
        build(gradle, 'classes')
        assert exists(GENERATED_BOOK)
        schema(SCHEMA.replace('Book', 'Volume'))

        when:
        def result = build(gradle, 'classes')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        exists('build/generated/sources/graphqlTools/main/example/model/Volume.java')
        exists('build/classes/java/main/example/model/Volume.class')
        !exists(GENERATED_BOOK)
        !exists('build/classes/java/main/example/model/Book.class')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a changed option regenerates into the new package, and the old option comes back from the cache on Gradle #gradle"() {
        given:
        plainProject()
        build(gradle, 'classes')

        when:
        write('build.gradle.kts', plainBuild('codegen { packageName = "example.changed" }'))
        def changed = build(gradle, 'classes')
        def changedBook = exists('build/generated/sources/graphqlTools/main/example/changed/model/Book.java')
        def oldBook = exists(GENERATED_BOOK)
        write('build.gradle.kts', plainBuild())
        def reverted = build(gradle, 'classes')

        then:
        outcome(changed, ':generateGraphQL') == TaskOutcome.SUCCESS
        changedBook
        !oldBook
        outcome(reverted, ':generateGraphQL') == TaskOutcome.FROM_CACHE
        exists(GENERATED_BOOK)
        !exists('build/generated/sources/graphqlTools/main/example/changed/model/Book.java')

        where:
        gradle << GRADLE_VERSIONS
    }

    private void moduleProject() {
        write('settings.gradle.kts', pluginRepositories() + """
            rootProject.name = "sample"
            include("contracts", "app")
            buildCache { local { directory = file("${buildCache.toString().replace('\\', '/')}") } }
        """.stripIndent())
        write('contracts/build.gradle.kts', kotlinBuild('codegen { packageName = "example" }', '`java-library`') + dependencies('api'))
        write('contracts/src/main/resources/graphql/schema.graphqls', SCHEMA)
        write('app/build.gradle.kts', """
            plugins {
                java
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            dependencies {
                implementation(project(":contracts"))
            }
        """.stripIndent())
        write('app/src/main/java/app/Main.java', 'package app;\n\nimport example.model.Book;\n\npublic class Main {\n    public static Book book() {\n' +
                '        return new Book("1", "Title");\n    }\n}\n')
    }

    @Unroll
    def "the schema module generates once, the consuming module compiles against it, and a clean build restores it from the cache on Gradle #gradle"() {
        given:
        settings()
        moduleProject()

        when:
        def first = build(gradle, ':app:classes')
        def second = build(gradle, ':app:classes')
        write('contracts/src/main/resources/graphql/schema.graphqls', SCHEMA.replace('title: String!', 'title: String!\n  subtitle: String'))
        write('app/src/main/java/app/Main.java', 'package app;\n\nimport example.model.Book;\n\npublic class Main {\n    public static Book book() {\n' +
                '        return new Book("1", "Title", "Subtitle");\n    }\n}\n')
        def edited = build(gradle, ':app:classes')
        def restored = build(gradle, 'clean', ':app:classes')

        then:
        outcome(first, ':contracts:generateGraphQL') == TaskOutcome.SUCCESS
        outcome(first, ':app:compileJava') == TaskOutcome.SUCCESS
        outcome(second, ':contracts:generateGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(second, ':app:compileJava') == TaskOutcome.UP_TO_DATE
        outcome(edited, ':contracts:generateGraphQL') == TaskOutcome.SUCCESS
        outcome(edited, ':app:compileJava') == TaskOutcome.SUCCESS
        outcome(restored, ':contracts:generateGraphQL') == TaskOutcome.FROM_CACHE
        exists('contracts/build/generated/sources/graphqlTools/main/example/model/Book.java')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the configuration cache is stored, then reused, across the schema module and the consuming module on Gradle #gradle"() {
        given:
        settings()
        moduleProject()

        when:
        def stored = build(gradle, CONFIGURATION_CACHE, ':app:classes')
        def reused = build(gradle, CONFIGURATION_CACHE, ':app:classes')
        write('contracts/src/main/resources/graphql/schema.graphqls', SCHEMA + GENRE)
        def edited = build(gradle, CONFIGURATION_CACHE, ':app:classes')

        then:
        stored.output.contains('Configuration cache entry stored.')
        outcome(stored, ':contracts:generateGraphQL') == TaskOutcome.SUCCESS
        !cacheProblems(stored)
        reused.output.contains('Reusing configuration cache.')
        outcome(reused, ':contracts:generateGraphQL') == TaskOutcome.UP_TO_DATE
        edited.output.contains('Reusing configuration cache.')
        outcome(edited, ':contracts:generateGraphQL') == TaskOutcome.SUCCESS
        exists('contracts/build/generated/sources/graphqlTools/main/example/model/Genre.java')

        where:
        gradle << GRADLE_VERSIONS
    }
}

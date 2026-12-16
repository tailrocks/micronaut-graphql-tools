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

import org.gradle.testkit.runner.TaskOutcome

import java.nio.file.Files
import java.util.stream.Collectors

/**
 * The generated sources reach the compilers of a Java, a Kotlin (KSP and kapt) and a Groovy project: the language compile task
 * alone runs the generation first, the sources of the project compile against the generated enum, records and sealed interfaces
 * of a real schema, Micronaut's processors introspect the generated records and interfaces, and {@code sourcesJar} carries the
 * generated files.
 */
class GeneratedSourceSetsFunctionalSpec extends LanguageProjectsFunctionalSpec {

    private static final List<String> GENERATED_FILES = [
            'example/model/Genre.java', 'example/model/Node.java', 'example/model/Book.java', 'example/model/Author.java',
            'example/model/SearchResult.java']

    private List<String> sourcesJarEntries() {
        def jar = Files.list(project.resolve('build/libs')).withCloseable { it.collect(Collectors.toList()) }
                .find { it.fileName.toString().endsWith('-sources.jar') }
        new java.util.zip.ZipFile(jar.toFile()).withCloseable { zip -> zip.entries().collect { it.name } }
    }

    def "compileJava alone generates first, and Micronaut introspects the generated class on Gradle #gradle"() {
        given:
        javaProject()

        when:
        def result = build(gradle, 'compileJava')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':compileJava').outcome == TaskOutcome.SUCCESS
        ranBefore(result, ':generateGraphQL', ':compileJava')
        introspected()

        where:
        gradle << GRADLE_VERSIONS
    }

    def "sourcesJar alone generates first and carries the generated files on Gradle #gradle"() {
        given:
        javaProject()

        when:
        def result = build(gradle, 'sourcesJar')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        ranBefore(result, ':generateGraphQL', ':sourcesJar')
        sourcesJarEntries().containsAll(GENERATED_FILES)

        where:
        gradle << GRADLE_VERSIONS
    }

    def "kspKotlin alone generates first, and the build compiles the Kotlin source against the generated Java"() {
        given:
        kotlinProject('id("com.google.devtools.ksp") version "' + System.getProperty('plugin.ksp') + '"',
                platform('ksp') + '\nksp("io.micronaut:micronaut-inject-kotlin")')

        when:
        def first = build(CURRENT, 'kspKotlin')
        def second = build(CURRENT, 'build')

        then:
        ranBefore(first, ':generateGraphQL', ':kspKotlin')
        second.task(':compileKotlin').outcome == TaskOutcome.SUCCESS
        second.task(':compileJava').outcome == TaskOutcome.SUCCESS
        introspected()
    }

    def "kaptGenerateStubsKotlin alone generates first, and the build compiles the Kotlin source against the generated Java"() {
        given:
        kotlinProject('id("org.jetbrains.kotlin.kapt") version "' + System.getProperty('plugin.kotlin') + '"',
                platform('kapt') + '\nkapt("io.micronaut:micronaut-inject-java")')

        when:
        def first = build(CURRENT, 'kaptGenerateStubsKotlin')
        def second = build(CURRENT, 'build')

        then:
        ranBefore(first, ':generateGraphQL', ':kaptGenerateStubsKotlin')
        second.task(':compileKotlin').outcome == TaskOutcome.SUCCESS
        introspected()
    }

    def "compileGroovy alone generates first, and the Groovy source compiles against the generated Java on Gradle #gradle"() {
        given:
        groovyProject()

        when:
        def result = build(gradle, 'compileGroovy')

        then:
        ranBefore(result, ':generateGraphQL', ':compileJava')
        result.task(':compileGroovy').outcome == TaskOutcome.SUCCESS
        introspected()

        where:
        gradle << GRADLE_VERSIONS
    }

    def "compileGroovy alone generates Groovy sources first, and groovyc compiles and introspects them on Gradle #gradle"() {
        given:
        generatedGroovyProject()

        when:
        def result = build(gradle, 'compileGroovy')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':compileGroovy').outcome == TaskOutcome.SUCCESS
        ranBefore(result, ':generateGraphQL', ':compileGroovy')
        result.task(':compileJava').outcome == TaskOutcome.NO_SOURCE
        Files.exists(project.resolve('build/generated/sources/graphqlTools/main/example/model/Book.groovy'))
        !Files.exists(project.resolve('build/generated/sources/graphqlTools/main/example/model/Book.java'))
        introspected()

        where:
        gradle << GRADLE_VERSIONS
    }

    def "sourcesJar of a Groovy project carries the generated Groovy files"() {
        given:
        generatedGroovyProject()

        when:
        def result = build(CURRENT, 'sourcesJar')

        then:
        ranBefore(result, ':generateGraphQL', ':sourcesJar')
        sourcesJarEntries().containsAll(GENERATED_FILES.collect { it.replace('.java', '.groovy') })
    }

    def "a Groovy generation is up to date, restored from the build cache, and drops the source and class of a removed type"() {
        given:
        generatedGroovyProject()
        write('src/main/resources/graphql/extra.graphqls', 'enum Mood {\n  CALM\n}\n')
        def mood = 'build/generated/sources/graphqlTools/main/example/model/Mood.groovy'

        when:
        def first = build(CURRENT, 'classes')
        def second = build(CURRENT, 'classes')
        def restored = build(CURRENT, 'clean', 'classes')

        then:
        first.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        exists(mood)
        second.task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE
        second.task(':compileGroovy').outcome == TaskOutcome.UP_TO_DATE
        restored.task(':generateGraphQL').outcome == TaskOutcome.FROM_CACHE
        exists(mood)
        exists('build/classes/groovy/main/example/model/Mood.class')

        when:
        Files.delete(project.resolve('src/main/resources/graphql/extra.graphqls'))
        def removed = build(CURRENT, 'classes')

        then:
        removed.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        !exists(mood)
        !exists('build/classes/groovy/main/example/model/Mood.class')
        exists('build/generated/sources/graphqlTools/main/example/model/Book.groovy')
    }
}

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
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.stream.Collectors

/**
 * The generated client sources reach the compilers of a Java, a Kotlin (KSP and kapt) and a Groovy project: the language compile task
 * alone runs the generation first, the project's own source calls the generated request classes, the processors of Micronaut
 * Serialization introspect the generated records, the Java compile is incremental and its result is reused from the build cache and
 * the configuration cache. The generator adds the client library to the project, as it does for an application.
 */
class ClientSourceSetsFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String SPEC = '''
        codegen {
            mode = Mode.CLIENT
            packageName = "example.library"
            schemaDirs.from("src/main/graphql/schema")
            client {
                operations {
                    dirs.from("src/main/graphql/operations", "../shared")
                }
            }
        }
    '''
    private static final List<String> INTROSPECTIONS = ['$GetBookBook$Introspection.class', '$GetBookVariables$Introspection.class',
                                                        '$BookInput$Introspection.class']

    private static final String REPOSITORIES = 'repositories {\n    exclusiveContent { forRepository { maven { url = uri("%s") } }; filter { includeGroup("io.micronaut.graphql.tools") } }\n    mavenCentral()\n}\n'

    private String buildScript(String plugins, String dependencies, String extra = '') {
        """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                $plugins
                id("io.micronaut.graphql.tools")
            }
            ${String.format(REPOSITORIES, repository())}
            graphqlTools {
                $SPEC
            }
            java {
                sourceCompatibility = JavaVersion.VERSION_25
                targetCompatibility = JavaVersion.VERSION_25
            }
            $extra
            dependencies {
                ${platform('implementation')}
                implementation("io.micronaut.serde:micronaut-serde-jackson")
                $dependencies
            }
        """.stripIndent()
    }

    private void documents() {
        settings()
        files('src/main/graphql/schema', SCHEMA_FILES)
        files('src/main/graphql/operations', OPERATIONS)
        filesOutside('shared', SHARED_OPERATIONS)
    }

    private void javaProject(boolean processors = true) {
        documents()
        write('build.gradle.kts', buildScript('java', processors ? """
                ${platform('annotationProcessor')}
                annotationProcessor("io.micronaut:micronaut-inject-java")
                annotationProcessor("io.micronaut.serde:micronaut-serde-processor")
        """ : '', 'java { withSourcesJar() }'))
        write('src/main/java/example/App.java', '''package example;

import example.library.model.AuthorWithBooks;
import example.library.model.AuthorWithBooksVariables;
import example.library.model.Genre;
import example.library.model.GetBook;
import example.library.model.GetBookVariables;

public class App {
    public static String document() {
        return new GetBook(new GetBookVariables("1")).getDocument();
    }

    public static String shared() {
        return new AuthorWithBooks(new AuthorWithBooksVariables("1")).getName();
    }

    public static Genre genre() {
        return Genre.FANTASY;
    }
}
''')
    }

    private void kotlinProject(String processorPlugin, String processors) {
        documents()
        write('build.gradle.kts', buildScript("""id("org.jetbrains.kotlin.jvm") version "${System.getProperty('plugin.kotlin')}"
                $processorPlugin""", processors, '''kotlin {
                compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25) }
            }'''))
        write('src/main/kotlin/example/App.kt', '''package example

import example.library.model.AuthorWithBooks
import example.library.model.AuthorWithBooksVariables
import example.library.model.Genre
import example.library.model.GetBook
import example.library.model.GetBookVariables

object App {
    fun document(): String = GetBook(GetBookVariables("1")).getDocument()

    fun shared(): String = AuthorWithBooks(AuthorWithBooksVariables("1")).getName()

    fun genre(): Genre = Genre.FANTASY
}
''')
    }

    private void groovyProject() {
        documents()
        write('build.gradle.kts', buildScript('groovy', """
                ${platform('annotationProcessor')}
                ${platform('compileOnly')}
                implementation("org.apache.groovy:groovy:${System.getProperty('plugin.groovy')}")
                annotationProcessor("io.micronaut:micronaut-inject-java")
                annotationProcessor("io.micronaut.serde:micronaut-serde-processor")
                compileOnly("io.micronaut:micronaut-inject-groovy")
        """))
        write('src/main/groovy/example/App.groovy', '''package example

import example.library.model.AuthorWithBooks
import example.library.model.AuthorWithBooksVariables
import example.library.model.Genre
import example.library.model.GetBook
import example.library.model.GetBookVariables

class App {
    static String document() { new GetBook(new GetBookVariables('1')).getDocument() }

    static String shared() { new AuthorWithBooks(new AuthorWithBooksVariables('1')).getName() }

    static Genre genre() { Genre.FANTASY }
}
''')
    }

    private boolean introspected() {
        def names = Files.walk(project.resolve('build')).withCloseable { paths ->
            paths.map { it.fileName.toString() }.collect(Collectors.toSet())
        }
        names.containsAll(INTROSPECTIONS)
    }

    private static boolean ranBefore(BuildResult result, String first, String second) {
        def paths = result.tasks*.path
        paths.contains(first) && paths.contains(second) && paths.indexOf(first) < paths.indexOf(second)
    }

    private List<String> sourcesJarEntries() {
        def jar = Files.list(project.resolve('build/libs')).withCloseable { it.collect(Collectors.toList()) }
                .find { it.fileName.toString().endsWith('-sources.jar') }
        new java.util.zip.ZipFile(jar.toFile()).withCloseable { zip -> zip.entries().collect { it.name } }
    }

    @Unroll
    def "compileJava alone generates first, the source calls the generated request, and Serde introspects the records on Gradle #gradle"() {
        given:
        javaProject()

        when:
        def result = build(gradle, 'compileJava')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':compileJava') == TaskOutcome.SUCCESS
        ranBefore(result, ':generateGraphQL', ':compileJava')
        introspected()

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "sourcesJar alone generates first and carries the generated client files on Gradle #gradle"() {
        given:
        javaProject()

        when:
        def result = build(gradle, 'sourcesJar')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        ranBefore(result, ':generateGraphQL', ':sourcesJar')
        sourcesJarEntries().containsAll(['example/library/model/GetBook.java', 'example/library/model/GetBookVariables.java',
                                         'example/library/model/AuthorWithBooks.java', 'example/library/model/Genre.java'])

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the compile of the generated client is reused from the build cache and the configuration cache on Gradle #gradle"() {
        given:
        javaProject()

        when:
        def first = build(gradle, 'compileJava')
        build(gradle, 'clean')
        def restored = build(gradle, 'compileJava')
        build(gradle, 'clean')
        def stored = build(gradle, 'compileJava', CONFIGURATION_CACHE)
        def reused = build(gradle, 'compileJava', CONFIGURATION_CACHE)

        then:
        outcome(first, ':compileJava') == TaskOutcome.SUCCESS
        outcome(restored, ':generateGraphQL') == TaskOutcome.FROM_CACHE
        outcome(restored, ':compileJava') == TaskOutcome.FROM_CACHE
        outcome(stored, ':compileJava') == TaskOutcome.FROM_CACHE
        stored.output.contains('Configuration cache entry stored')
        !cacheProblems(stored)
        reused.output.contains('Reusing configuration cache')
        outcome(reused, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(reused, ':compileJava') == TaskOutcome.UP_TO_DATE
        !cacheProblems(reused)

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a change to one document recompiles the classes of its operation only on Gradle #gradle"() {
        given:
        javaProject(false)
        build(gradle, 'compileJava')
        def classes = project.resolve('build/classes/java/main/example/library/model')
        // a class that the next build rewrites gets a newer time than this one, whatever the resolution of the file system
        classes.toFile().listFiles().each { Files.setLastModifiedTime(it.toPath(), FileTime.from(Instant.parse('2020-01-01T00:00:00Z'))) }
        def untouched = ['ListBooks.class', 'ListBooksVariables.class', 'AuthorWithBooks.class'].collectEntries {
            [(it): Files.getLastModifiedTime(classes.resolve(it))]
        }
        def changed = Files.getLastModifiedTime(classes.resolve('GetBookBook.class'))

        when:
        write('src/main/graphql/operations/GetBook.graphql', 'query GetBook($id: ID!) { book(id: $id) { id title } }\n')
        def result = build(gradle, 'compileJava')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':compileJava') == TaskOutcome.SUCCESS
        untouched.every { name, time -> Files.getLastModifiedTime(classes.resolve(name)) == time }
        Files.getLastModifiedTime(classes.resolve('GetBookBook.class')) > changed

        where:
        gradle << GRADLE_VERSIONS
    }

    def "kspKotlin alone generates first, and the build compiles the Kotlin source against the generated client"() {
        given:
        kotlinProject('id("com.google.devtools.ksp") version "' + System.getProperty('plugin.ksp') + '"',
                platform('ksp') + '\nksp("io.micronaut:micronaut-inject-kotlin")\nksp("io.micronaut.serde:micronaut-serde-processor")')

        when:
        def first = build(CURRENT, 'kspKotlin')
        def second = build(CURRENT, 'build')

        then:
        ranBefore(first, ':generateGraphQL', ':kspKotlin')
        outcome(second, ':compileKotlin') == TaskOutcome.SUCCESS
        outcome(second, ':compileJava') == TaskOutcome.SUCCESS
        introspected()
    }

    def "kaptGenerateStubsKotlin alone generates first, and the build compiles the Kotlin source against the generated client"() {
        given:
        kotlinProject('id("org.jetbrains.kotlin.kapt") version "' + System.getProperty('plugin.kotlin') + '"',
                platform('kapt') + '\nkapt("io.micronaut:micronaut-inject-java")\nkapt("io.micronaut.serde:micronaut-serde-processor")')

        when:
        def first = build(CURRENT, 'kaptGenerateStubsKotlin')
        def second = build(CURRENT, 'build')

        then:
        ranBefore(first, ':generateGraphQL', ':kaptGenerateStubsKotlin')
        outcome(second, ':compileKotlin') == TaskOutcome.SUCCESS
        introspected()
    }

    @Unroll
    def "compileGroovy alone generates first, and the Groovy source compiles against the generated client on Gradle #gradle"() {
        given:
        groovyProject()

        when:
        def result = build(gradle, 'compileGroovy')

        then:
        ranBefore(result, ':generateGraphQL', ':compileJava')
        outcome(result, ':compileGroovy') == TaskOutcome.SUCCESS
        introspected()

        where:
        gradle << GRADLE_VERSIONS
    }
}

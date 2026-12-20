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

/**
 * The plugin {@code io.micronaut.graphql.tools.client} and the preset {@code GENERATED_TYPES_CLIENT}, in builds of Gradle TestKit: a
 * module with the plugin and the package name compiles the generated client against the library that the plugin adds as an {@code api}
 * dependency, the missing Micronaut Serialization processor is a warning that names it, and the preset and an explicit option work
 * with the configuration cache.
 */
class ClientConventionFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String SERDE_WARNING = 'does not declare it'
    private static final String PROCESSOR = 'io.micronaut.serde:micronaut-serde-processor'
    private static final String JACKSON = 'io.micronaut.serde:micronaut-serde-jackson'

    private static final String PROCESSORS = """
                ${platform('annotationProcessor')}
                annotationProcessor("io.micronaut:micronaut-inject-java")
                annotationProcessor("io.micronaut.serde:micronaut-serde-processor")
    """

    private String clientBuild(String codegen = '', String dependencies = PROCESSORS, String extension = '', boolean jackson = true) {
        """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                id("io.micronaut.graphql.tools.client")
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            java {
                sourceCompatibility = JavaVersion.VERSION_25
                targetCompatibility = JavaVersion.VERSION_25
            }
            graphqlTools {
                codegen {
                    packageName = "example.library"
                    schemaDirs.from("src/main/graphql/schema")
                    client { operations { dirs.from("src/main/graphql/operations") } }
                    $codegen
                }
                $extension
            }
            dependencies {
                ${platform('implementation')}
                ${jackson ? 'implementation("io.micronaut.serde:micronaut-serde-jackson")' : ''}
                $dependencies
            }
            tasks.register("showDependencies") {
                val api = configurations.getByName("apiElements").allDependencies.map { "\${it.group}:\${it.name}" }
                val implementation = configurations.getByName("implementation").dependencies.map { "\${it.group}:\${it.name}" }
                doLast {
                    api.forEach { println("API \$it") }
                    implementation.forEach { println("IMPLEMENTATION \$it") }
                }
            }
        """.stripIndent()
    }

    private void documents() {
        settings()
        files('src/main/graphql/schema', SCHEMA_FILES)
        files('src/main/graphql/operations', OPERATIONS)
    }

    def "a module with the plugin and a package name generates the client and compiles it against the api dependency on Gradle #gradle"() {
        given:
        documents()
        write('build.gradle.kts', clientBuild())
        write('src/main/java/example/App.java', '''package example;

import example.library.GetBook;
import example.library.GetBookVariables;

public class App {
    public static String document() {
        return new GetBook(new GetBookVariables("1")).getDocument();
    }
}
''')

        when:
        def result = build(gradle, 'compileJava', 'showDependencies', CONFIGURATION_CACHE)

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':compileJava') == TaskOutcome.SUCCESS
        !cacheProblems(result)
        !result.output.contains(SERDE_WARNING)
        // the model package is the package name, and the spec is a client
        snapshot(sourcesOf('main')).keySet().containsAll(['example/library/GetBook.java', 'example/library/GetBookVariables.java', 'example/library/BookInput.java'])
        // the library is an api dependency, so it is in the api of the module; the plugin adds no implementation dependency and no server runtime
        result.output.contains('API io.micronaut.graphql.tools:micronaut-graphql-tools-client')
        !result.output.contains('IMPLEMENTATION io.micronaut.graphql.tools')
        !result.output.contains('API io.micronaut.graphql.tools:micronaut-graphql-tools\n')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a module that declares no Micronaut Serialization gets a warning that names the processor and the Jackson module, and still builds, with the configuration cache on Gradle #gradle"() {
        given:
        documents()
        write('build.gradle.kts', clientBuild('', '', '', false))

        when:
        def first = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def second = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        outcome(first, ':generateGraphQL') == TaskOutcome.SUCCESS
        first.output.contains(SERDE_WARNING)
        first.output.contains('annotationProcessor("' + PROCESSOR + '")')
        first.output.contains('compileOnly("' + JACKSON + '")')
        !cacheProblems(first)
        first.output.contains('Configuration cache entry stored')
        outcome(second, ':generateGraphQL') == TaskOutcome.UP_TO_DATE || outcome(second, ':generateGraphQL') == TaskOutcome.FROM_CACHE
        second.output.contains('Reusing configuration cache')
        !cacheProblems(second)

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a module that declares only the Jackson module is told about the processor alone on Gradle #gradle"() {
        given:
        documents()
        write('build.gradle.kts', clientBuild('', ''))

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        result.output.contains(SERDE_WARNING)
        result.output.contains('annotationProcessor("' + PROCESSOR + '")')
        !result.output.contains('compileOnly("' + JACKSON + '")')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a processor that the build declares after the plugin silences the warning on Gradle #gradle"() {
        given:
        documents()
        write('build.gradle.kts', clientBuild('', '', '') + '''
            afterEvaluate {
                dependencies { add("annotationProcessor", "io.micronaut.serde:micronaut-serde-processor") }
            }
        ''')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        !result.output.contains(SERDE_WARNING)

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the client preset sets the five options as defaults and an explicit option overrides one of them on Gradle #gradle"() {
        given:
        documents()
        write('src/main/graphql/schema/moment.graphqls', 'scalar Moment\n\nextend type Book {\n  published: Moment\n}\n')
        write('src/main/graphql/operations/GetBook.graphql', 'query GetBook($id: ID!) { book(id: $id) { id title published } }\n')
        write('build.gradle.kts', clientBuild('compatibility = Compatibility.GENERATED_TYPES_CLIENT'))

        when:
        def preset = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def sources = snapshot(sourcesOf('main'))

        then: 'the legacy style, the split layout, the unmapped scalar as Object with a warning'
        outcome(preset, ':generateGraphQL') == TaskOutcome.SUCCESS
        !cacheProblems(preset)
        preset.output.contains('unmapped-scalar-object')
        sources.keySet().containsAll(['example/library/GetBookQuery.java', 'example/library/type/BookInput.java', 'example/library/type/Genre.java'])
        sources['example/library/GetBookQuery.java'].contains('Object published')

        when: 'the layout is set explicitly, and the preset keeps the rest'
        write('build.gradle.kts', clientBuild('''
                compatibility = Compatibility.GENERATED_TYPES_CLIENT
                client { packageLayout = ClientPackageLayout.FLAT }
        '''))
        def flat = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def flatSources = snapshot(sourcesOf('main'))

        then:
        outcome(flat, ':generateGraphQL') == TaskOutcome.SUCCESS
        !cacheProblems(flat)
        flatSources.keySet().containsAll(['example/library/GetBookQuery.java', 'example/library/BookInput.java'])
        !flatSources.keySet().any { it.startsWith('example/library/type/') }

        when: 'the unmapped scalar is an error again by an explicit option, which is the default of the generator and not of the preset'
        write('build.gradle.kts', clientBuild('''
                compatibility = Compatibility.GENERATED_TYPES_CLIENT
                client { unmappedScalars = UnmappedScalars.ERROR }
        '''))
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.output.contains('unmapped-scalar')
        !failed.output.contains('unmapped-scalar-object')

        where:
        gradle << GRADLE_VERSIONS
    }
}

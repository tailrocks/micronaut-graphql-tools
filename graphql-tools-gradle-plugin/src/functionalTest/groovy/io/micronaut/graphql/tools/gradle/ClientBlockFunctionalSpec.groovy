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
 * The client block of a spec: a client that sets every client option through {@code client { }} generates in the Kotlin DSL and in
 * the Groovy DSL, is up to date, comes from the build cache and reuses the configuration cache, and a client option in server mode
 * fails the task with its path in the block.
 */
class ClientBlockFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String CLIENT_SPEC = '''
            codegen("legacy") {
                mode = Mode.CLIENT
                packageName = "example.legacy"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    style = ClientStyle.APOLLO_LEGACY
                    packageLayout = ClientPackageLayout.SPLIT
                    operationPackages = OperationPackages.SOURCE
                    typePackage = "example.legacy.types"
                    fragmentPackage = "example.legacy.parts"
                    interfaceName = "LegacyClient"
                    id = "legacy"
                    schema = "server"
                    generateInterface = true
                    generateClass = true
                    className = "LegacyOperations"
                    duplicateOperations = DuplicateOperations.DEDUPLICATE
                    deprecatedRequiredInputs = DeprecatedRequiredInputs.ALLOW
                    unmappedScalars = UnmappedScalars.OBJECT
                    operations {
                        dirs.from("src/main/graphql/operations")
                        includes = listOf("**/*.graphql")
                        excludes = listOf("**/draft/**")
                    }
                }
            }
    '''

    private void sources() {
        settings()
        files('src/main/graphql/schema', SCHEMA_FILES)
        files('src/main/graphql/operations', OPERATIONS)
    }

    private void groovyDsl(String specs) {
        sources()
        write('build.gradle', """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                id 'java'
                id 'io.micronaut.graphql.tools'
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri('${repository()}') } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                addRuntimeDependency = false
                $specs
            }
        """.stripIndent())
    }

    private static String groovy(String specs) {
        specs.replace('codegen("', "codegen('").replaceAll(/codegen\('(\w+)"\)/, "codegen('\$1')").replaceAll(/"([\w.]+)"/, "'\$1'")
                .replace('includes = listOf(', 'includes = [').replace('excludes = listOf(', 'excludes = [')
                .replaceAll(/(\[[^\n]*)\)\n/, '$1]\n')
    }

    def "the Kotlin DSL sets every client option through client and generates, is up to date and comes from the cache on Gradle #gradle"() {
        given:
        sources()
        write('build.gradle.kts', kotlinBuild(CLIENT_SPEC))

        when:
        def first = build(gradle, 'generateLegacyGraphQL')

        then:
        outcome(first, ':generateLegacyGraphQL') == TaskOutcome.SUCCESS
        exists(sourcesOf('legacy') + '/example/legacy/model/AddBookMutation.java')
        exists(sourcesOf('legacy') + '/example/legacy/types/BookInput.java')
        exists(sourcesOf('legacy') + '/example/legacy/LegacyClient.java')
        exists(sourcesOf('legacy') + '/example/legacy/LegacyOperations.java')
        project.resolve(sourcesOf('legacy') + '/example/legacy/LegacyClient.java').text.contains('"legacy"')

        when:
        def again = build(gradle, 'generateLegacyGraphQL')
        build(gradle, 'clean')
        def restored = build(gradle, 'generateLegacyGraphQL')

        then:
        outcome(again, ':generateLegacyGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(restored, ':generateLegacyGraphQL') == TaskOutcome.FROM_CACHE

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the configuration cache stores and reuses the client block on Gradle #gradle"() {
        given:
        sources()
        write('build.gradle.kts', kotlinBuild(CLIENT_SPEC))

        when:
        def first = build(gradle, CONFIGURATION_CACHE, 'generateLegacyGraphQL')
        def second = build(gradle, CONFIGURATION_CACHE, 'generateLegacyGraphQL')

        then:
        !cacheProblems(first)
        second.output.contains('Reusing configuration cache')
        outcome(second, ':generateLegacyGraphQL') == TaskOutcome.UP_TO_DATE

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a client option is an input of the task: a changed value reruns the generation on Gradle #gradle"() {
        given:
        sources()
        write('build.gradle.kts', kotlinBuild(CLIENT_SPEC))
        build(gradle, 'generateLegacyGraphQL')

        when:
        write('build.gradle.kts', project.resolve('build.gradle.kts').text.replace('interfaceName = "LegacyClient"', 'interfaceName = "OtherClient"'))
        def result = build(gradle, 'generateLegacyGraphQL')

        then:
        outcome(result, ':generateLegacyGraphQL') == TaskOutcome.SUCCESS
        exists(sourcesOf('legacy') + '/example/legacy/OtherClient.java')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the Groovy DSL sets every client option through client and generates on Gradle #gradle"() {
        given:
        groovyDsl(groovy(CLIENT_SPEC))

        when:
        def result = build(gradle, 'generateLegacyGraphQL')

        then:
        outcome(result, ':generateLegacyGraphQL') == TaskOutcome.SUCCESS
        exists(sourcesOf('legacy') + '/example/legacy/types/BookInput.java')
        exists(sourcesOf('legacy') + '/example/legacy/LegacyClient.java')

        when:
        def again = build(gradle, 'generateLegacyGraphQL')

        then:
        outcome(again, ':generateLegacyGraphQL') == TaskOutcome.UP_TO_DATE

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a client option in server mode fails with its path in the block and the mode it needs, in the Kotlin DSL on Gradle #gradle"() {
        given:
        sources()
        write('build.gradle.kts', kotlinBuild('''
            codegen("server") {
                packageName = "example.server"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    style = ClientStyle.APOLLO_LEGACY
                    operations { excludes = listOf("**/draft/**") }
                }
            }
        '''))

        when:
        def failed = buildAndFail(gradle, 'generateServerGraphQL')

        then:
        failed.output.contains("The spec 'server' sets client.style, client.operations.excludes, which needs mode = Mode.CLIENT")

        where:
        gradle << GRADLE_VERSIONS
    }

    def "an operation directory in server mode fails with its path in the Groovy DSL on Gradle #gradle"() {
        given:
        groovyDsl('''
            codegen('server') {
                packageName = 'example.server'
                schemaDirs.from('src/main/graphql/schema')
                client { operations { dirs.from('src/main/graphql/operations') } }
            }
        ''')

        when:
        def failed = buildAndFail(gradle, 'generateServerGraphQL')

        then:
        failed.output.contains("The spec 'server' sets client.operations.dirs, which needs mode = Mode.CLIENT")

        where:
        gradle << GRADLE_VERSIONS
    }
}

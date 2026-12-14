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
import spock.lang.Unroll

/**
 * The enum options of a spec are typed properties: a build sets every one of them with the constant of a plugin enum, in the Kotlin
 * DSL and in the Groovy DSL, generates, and keeps the up-to-date, build cache and configuration cache behaviour of the string form.
 */
class TypedEnumOptionsFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String SERVER_SPEC = '''
            codegen("server") {
                packageName = "example.server"
                schemaDirs.from("src/main/graphql/schema")
                publishTypeMappings = false
                language = Language.JAVA
                mode = Mode.SERVER
                compatibility = Compatibility.NONE
                modelStyle = ModelStyle.RECORD
                sealedAbstractTypes = SealedAbstractTypes.NEVER
                inputOmission = InputOmission.ARGUMENT_VALUE
                rootContracts = RootContracts.PER_TYPE
                typeContracts = TypeContracts.PER_FIELD
                nameConstants = NameConstants.TYPES
                duplicateTypes = DuplicateTypes.MERGE
            }
    '''

    private static final String CLIENT_SPEC = '''
            codegen("client") {
                packageName = "example.client"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/operations")
                    }
                }
                publishTypeMappings = false
                language = Language.JAVA
                mode = Mode.CLIENT
                client {
                    unmappedScalars = UnmappedScalars.OBJECT
                    style = ClientStyle.APOLLO_LEGACY
                    packageLayout = ClientPackageLayout.SPLIT
                    operationPackages = OperationPackages.SOURCE
                    duplicateOperations = DuplicateOperations.DEDUPLICATE
                    deprecatedRequiredInputs = DeprecatedRequiredInputs.ALLOW
                }
            }
    '''

    private void sources() {
        settings()
        files('src/main/graphql/schema', SCHEMA_FILES)
        files('src/main/graphql/operations', OPERATIONS)
    }

    private void kotlinDsl() {
        sources()
        write('build.gradle.kts', kotlinBuild(SERVER_SPEC + CLIENT_SPEC))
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
                codegenSpecs.configureEach { rootContracts.convention(RootContracts.NONE) }
                $specs
            }
        """.stripIndent())
    }

    private static String groovy(String specs) {
        specs.replace('codegen("', "codegen('").replaceAll(/codegen\('(\w+)"\)/, "codegen('\$1')").replaceAll(/"([\w.]+)"/, "'\$1'")
    }

    @Unroll
    def "the Kotlin DSL sets every enum option with its constant and generates on Gradle #gradle"() {
        given:
        kotlinDsl()

        when:
        def first = build(gradle, 'generateServerGraphQL', 'generateClientGraphQL')

        then:
        outcome(first, ':generateServerGraphQL') == TaskOutcome.SUCCESS
        outcome(first, ':generateClientGraphQL') == TaskOutcome.SUCCESS
        exists(sourcesOf('server') + '/example/server/resolver/QueryContract.java')
        exists(sourcesOf('server') + '/example/server/names/GraphQLTypeNames.java')
        exists(sourcesOf('client') + '/example/client/model/type/BookInput.java')

        when: 'nothing changed'
        def again = build(gradle, 'generateServerGraphQL', 'generateClientGraphQL')

        then:
        outcome(again, ':generateServerGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(again, ':generateClientGraphQL') == TaskOutcome.UP_TO_DATE

        when: 'a clean build restores both from the build cache'
        build(gradle, 'clean')
        def restored = build(gradle, 'generateServerGraphQL', 'generateClientGraphQL')

        then:
        outcome(restored, ':generateServerGraphQL') == TaskOutcome.FROM_CACHE
        outcome(restored, ':generateClientGraphQL') == TaskOutcome.FROM_CACHE

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "an enum option is an input of the task: a different constant reruns the generation on Gradle #gradle"() {
        given:
        kotlinDsl()
        build(gradle, 'generateClientGraphQL')
        def flat = snapshot(sourcesOf('client'))

        when:
        write('build.gradle.kts', project.resolve('build.gradle.kts').text.replace('ClientPackageLayout.SPLIT', 'ClientPackageLayout.FLAT'))
        def result = build(gradle, 'generateClientGraphQL')

        then:
        outcome(result, ':generateClientGraphQL') == TaskOutcome.SUCCESS
        snapshot(sourcesOf('client')) != flat

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the configuration cache stores and reuses typed enum options on Gradle #gradle"() {
        given:
        kotlinDsl()

        when:
        def first = build(gradle, CONFIGURATION_CACHE, 'generateServerGraphQL', 'generateClientGraphQL')
        def second = build(gradle, CONFIGURATION_CACHE, 'generateServerGraphQL', 'generateClientGraphQL')

        then:
        !cacheProblems(first)
        second.output.contains('Reusing configuration cache')
        outcome(second, ':generateClientGraphQL') == TaskOutcome.UP_TO_DATE

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the Groovy DSL sets every enum option with its constant and generates on Gradle #gradle"() {
        given:
        groovyDsl(groovy(SERVER_SPEC + CLIENT_SPEC))

        when:
        def result = build(gradle, 'generateServerGraphQL', 'generateClientGraphQL')

        then:
        outcome(result, ':generateServerGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':generateClientGraphQL') == TaskOutcome.SUCCESS
        exists(sourcesOf('client') + '/example/client/model/type/BookInput.java')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the Groovy DSL takes the constant name as a string too, and a wrong string is an error that names the enum and its constants on Gradle #gradle"() {
        given:
        groovyDsl(groovy(CLIENT_SPEC).replace('ClientStyle.APOLLO_LEGACY', "'APOLLO_LEGACY'"))

        when:
        def result = build(gradle, 'generateClientGraphQL')

        then:
        outcome(result, ':generateClientGraphQL') == TaskOutcome.SUCCESS
        exists(sourcesOf('client') + '/example/client/model/AddBookMutation.java')

        when:
        write('build.gradle', project.resolve('build.gradle').text.replace("'APOLLO_LEGACY'", "'LEGACY_APOLLO'"))
        def failed = buildAndFail(gradle, 'generateClientGraphQL')

        then:
        failed.output.contains('LEGACY_APOLLO')
        failed.output.contains('valid case insensitive values: DEFAULT, APOLLO_LEGACY')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a constant that the enum does not have is a compile error that names it in the Kotlin DSL on Gradle #gradle"() {
        given:
        sources()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; client { style = ClientStyle.LEGACY_APOLLO } }'))

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('LEGACY_APOLLO')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a wrong constant is a configuration error that names the constant and the enum in the Groovy DSL on Gradle #gradle"() {
        given:
        groovyDsl("codegen { packageName = 'example'; client { style = ClientStyle.LEGACY_APOLLO } }")

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('LEGACY_APOLLO')
        result.output.contains('ClientStyle')

        where:
        gradle << GRADLE_VERSIONS
    }
}

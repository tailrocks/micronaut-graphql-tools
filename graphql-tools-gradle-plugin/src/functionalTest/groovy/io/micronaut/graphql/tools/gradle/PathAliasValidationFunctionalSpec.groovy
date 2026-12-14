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

import java.nio.file.Files

/** Checks that path preflights preserve lexical diagnostics and reject aliases before output cleanup. */
class PathAliasValidationFunctionalSpec extends PluginFunctionalSpec {

    private static final String SCHEMA = 'type Query { keep: String }\n'
    private static final String SOURCE = 'package example; final class Handwritten {}\n'
    private static final String MERGE_SENTINEL = 'leave this file alone\n'
    private static final String ALIASED_OUTPUT = 'src/java-alias/generated/sources'
    private static final String ALIASED_OUTPUT_DIAGNOSTIC = "The output directory of the spec 'main' ($ALIASED_OUTPUT) " +
            'overlaps the source root src/main/java (src/main/java). ' +
            'Set graphqlTools.codegen.outputDirectory to a directory that only the task writes to, for example build/generated/sources/graphqlTools/main.'
    private static final String LEXICAL_INPUT_DIAGNOSTIC = "The output directory of the spec 'main' (build/generated) " +
            'holds the schema directory build/generated/schema-alias. ' +
            'Set graphqlTools.codegen.outputDirectory to a directory that only the task writes to, for example build/generated/sources/graphqlTools/main.'
    private static final String MERGED_DISABLED_SCHEMA_DIAGNOSTIC = "The merged GraphQL resources directory (late-build/generated/resources/graphqlTools-module) overlaps the schema directory of the spec 'main' late-build/generated/resources/graphqlTools-module/schema. Configure the build directory or input directory to avoid this overlap."

    @Unroll
    def "an output below an existing alias into a source root is rejected before generation on Gradle #gradle"() {
        given:
        settings()
        write('src/main/java/Handwritten.java', SOURCE)
        write('src/main/resources/graphql/schema.graphqls', SCHEMA)
        Files.createSymbolicLink(project.resolve('src/java-alias'), project.resolve('src/main/java').toAbsolutePath())
        write('build.gradle.kts', kotlinBuild("""
            codegen {
                packageName = "example"
                outputDirectory = layout.projectDirectory.dir("$ALIASED_OUTPUT")
            }
        """.stripIndent()))

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains(ALIASED_OUTPUT_DIAGNOSTIC)
        result.task(':validateGraphQLPaths')?.outcome == TaskOutcome.FAILED
        result.task(':generateGraphQL') == null || result.task(':generateGraphQL')?.outcome == TaskOutcome.SKIPPED
        Files.readString(project.resolve('src/main/java/Handwritten.java')) == SOURCE
        Files.readString(project.resolve('src/main/resources/graphql/schema.graphqls')) == SCHEMA
        !Files.exists(project.resolve(ALIASED_OUTPUT))

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a lexical input below output remains protected when its alias resolves outside on Gradle #gradle"() {
        given:
        settings()
        write('src/safe/schema/schema.graphqls', SCHEMA)
        Files.createDirectories(project.resolve('build/generated'))
        Files.createSymbolicLink(project.resolve('build/generated/schema-alias'), project.resolve('src/safe/schema').toAbsolutePath())
        write('build/generated/keep.txt', MERGE_SENTINEL)
        write('build.gradle.kts', kotlinBuild('''
            codegen {
                packageName = "example"
                outputDirectory = layout.projectDirectory.dir("build/generated")
                resourcesDirectory = layout.buildDirectory.dir("resources/graphqlTools/main")
                schemaDirs.from(layout.projectDirectory.dir("build/generated/schema-alias"))
            }
        '''.stripIndent()))

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains(LEXICAL_INPUT_DIAGNOSTIC)
        result.task(':validateGraphQLPaths')?.outcome == TaskOutcome.FAILED
        result.task(':generateGraphQL') == null || result.task(':generateGraphQL')?.outcome == TaskOutcome.SKIPPED
        Files.readString(project.resolve('src/safe/schema/schema.graphqls')) == SCHEMA
        Files.readString(project.resolve('build/generated/keep.txt')) == MERGE_SENTINEL
        Files.isSymbolicLink(project.resolve('build/generated/schema-alias'))

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "merge preflight protects a disabled spec schema under a late build directory on Gradle #gradle"() {
        given:
        settings()
        write('late-build/generated/resources/graphqlTools-module/schema/schema.graphqls', SCHEMA)
        write('late-build/generated/resources/graphqlTools-module/keep.txt', MERGE_SENTINEL)
        write('build.gradle.kts', kotlinBuild('''
            codegen {
                packageName = "example"
                enabled = false
                schemaDirs.from(layout.buildDirectory.dir("generated/resources/graphqlTools-module/schema"))
            }
        '''.stripIndent()) + '''
            afterEvaluate {
                layout.buildDirectory.set(layout.projectDirectory.dir("late-build"))
            }
        '''.stripIndent())

        when:
        def result = buildAndFail(gradle, 'mergeGraphQLResources')

        then:
        result.output.contains(MERGED_DISABLED_SCHEMA_DIAGNOSTIC)
        result.task(':validateMergedGraphQLResources')?.outcome == TaskOutcome.FAILED
        result.task(':mergeGraphQLResources') == null || result.task(':mergeGraphQLResources')?.outcome == TaskOutcome.SKIPPED
        result.task(':generateGraphQL') == null
        Files.readString(project.resolve('late-build/generated/resources/graphqlTools-module/schema/schema.graphqls')) == SCHEMA
        Files.readString(project.resolve('late-build/generated/resources/graphqlTools-module/keep.txt')) == MERGE_SENTINEL

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "merge preflight reads a disabled spec operation root without depending on its producer on Gradle #gradle"() {
        given:
        settings()
        write('src/client/schema/schema.graphqls', SCHEMA)
        write('build.gradle.kts', """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                java
                id("io.micronaut.graphql.tools")
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            val prepareOperations = tasks.register("prepareOperations") {
                dependsOn("processResources")
            }
            val preparedOperations = files(layout.buildDirectory.dir("prepared-operations")).builtBy(prepareOperations)
            graphqlTools {
                addRuntimeDependency = false
                codegenSpecs.configureEach { rootContracts.convention(RootContracts.NONE) }
                codegen("client") {
                    enabled = false
                    mode = Mode.CLIENT
                    schemaDirs.from(layout.projectDirectory.dir("src/client/schema"))
                    client {
                        operations {
                            dirs.from(preparedOperations)
                        }
                    }
                }
            }
        """.stripIndent())

        when:
        def result = build(gradle, 'mergeGraphQLResources')

        then:
        result.task(':validateMergedGraphQLResources')?.outcome == TaskOutcome.SUCCESS
        result.task(':mergeGraphQLResources')?.outcome == TaskOutcome.SUCCESS
        result.task(':prepareOperations') == null
        result.task(':processResources') == null
        result.task(':generateClientGraphQL') == null

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "merge preflight runs after a KSP task of the same build without pulling it in on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example" }') + '''
            tasks.register("kspKotlin") {
                doLast { layout.buildDirectory.dir("generated/ksp/main/java").get().asFile.mkdirs() }
            }
        '''.stripIndent())

        when:
        def ordered = build(gradle, 'validateMergedGraphQLResources', 'kspKotlin')
        def alone = build(gradle, 'validateMergedGraphQLResources')

        then:
        ordered.tasks*.path.indexOf(':kspKotlin') < ordered.tasks*.path.indexOf(':validateMergedGraphQLResources')
        alone.task(':validateMergedGraphQLResources')?.outcome == TaskOutcome.SUCCESS
        alone.task(':kspKotlin') == null

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "merge preflight is not ordered after a test KSP task that depends on processResources on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example" }') + '''
            tasks.register("kspTestKotlin") {
                dependsOn("processResources")
            }
        '''.stripIndent())

        when:
        def result = build(gradle, 'kspTestKotlin')

        then:
        result.task(':kspTestKotlin')?.outcome == TaskOutcome.SUCCESS
        result.task(':validateMergedGraphQLResources')?.outcome == TaskOutcome.SUCCESS

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a Java project without codegen specs runs help and registers no GraphQL tasks on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', kotlinBuild(''))

        when:
        def tasks = build(gradle, 'tasks', '--all').output
        def result = build(gradle, 'help')

        then:
        result.task(':help')?.outcome == TaskOutcome.SUCCESS
        !tasks.contains('generateGraphQL')
        !tasks.contains('mergeGraphQLResources')
        !tasks.contains('validateMergedGraphQLResources')

        where:
        gradle << GRADLE_VERSIONS
    }
}

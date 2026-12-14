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

/** Checks that generation safety runs before a cached output is restored or a task output directory is deleted. */
class PathValidationTimingFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String SENTINEL = 'class Hand { }\n'
    private static final String OTHER_SCHEMA = 'type Query { keep: String }\n'
    private static final String OTHER_OPERATIONS = 'query Keep { keep }\n'
    private static final String SOURCE_OUTPUT_GUARD = "The output directory of the spec 'main' (src/main/java) is the source root src/main/java. " +
            'Set graphqlTools.codegen.outputDirectory to a directory that only the task writes to, for example build/generated/sources/graphqlTools/main.'
    private static final String TEST_RESOURCES_OUTPUT_GUARD = "The resources directory of the spec 'main' (src/test/resources) is the source root of source set 'test' src/test/resources. " +
            'Set graphqlTools.codegen.resourcesDirectory to a directory that only the task writes to, for example build/generated/resources/graphqlTools/main.'
    private static final String CUSTOM_SOURCE_OUTPUT_GUARD = "The output directory of the spec 'main' (src/custom/java) is the source root src/custom/java. " +
            'Set graphqlTools.codegen.outputDirectory to a directory that only the task writes to, for example build/generated/sources/graphqlTools/main.'

    private String cacheBuild(String outputProperty) {
        kotlinBuild("""
            codegen {
                packageName = "example"
                $outputProperty = providers.gradleProperty("targetOutput").map { layout.projectDirectory.dir(it) }
            }
        """.stripIndent())
    }

    private String standardGroovyBuild(String codegen) {
        """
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
                $codegen
            }
        """.stripIndent()
    }

    private String customRootGroovyBuild(boolean addRootBeforePlugin, String outputDirectory = 'src/custom/java') {
        String pluginDeclaration = addRootBeforePlugin ? "id 'io.micronaut.graphql.tools' apply false" : "id 'io.micronaut.graphql.tools'"
        String applyPlugin = addRootBeforePlugin ? "apply plugin: 'io.micronaut.graphql.tools'" : ''
        """
            plugins {
                id 'java'
                $pluginDeclaration
            }
            sourceSets.main.java.srcDir 'src/custom/java'
            $applyPlugin
            repositories {
                exclusiveContent { forRepository { maven { url = uri('${repository()}') } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                addRuntimeDependency = false
                codegen {
                    packageName = 'example'
                    outputDirectory = layout.projectDirectory.dir('$outputDirectory')
                }
            }
        """.stripIndent()
    }

    private String siblingActualOverrideBuild(String outputProperty) {
        "import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask\n\n" + kotlinBuild("""
            codegen {
                packageName = "example"
                outputDirectory = layout.buildDirectory.dir("declared/main/sources")
                resourcesDirectory = layout.buildDirectory.dir("declared/main/resources")
            }
            codegen("other") {
                enabled = false
                publishTypeMappings = false
                packageName = "example.other"
                outputDirectory = layout.buildDirectory.dir("declared/other/sources")
                resourcesDirectory = layout.buildDirectory.dir("declared/other/resources")
            }
        """.stripIndent()) + """
            tasks.named<GenerateGraphQLTask>("generateGraphQL") {
                outputDirectory.set(layout.buildDirectory.dir("actual/main-output"))
            }
            tasks.named<GenerateGraphQLTask>("generateOtherGraphQL") {
                ${outputProperty}.set(layout.buildDirectory.dir("actual/main-output/other"))
            }
        """.stripIndent()
    }

    private String disjointActualOverridesBuild() {
        "import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask\n\n" + kotlinBuild("""
            codegen {
                packageName = "example"
                outputDirectory = layout.buildDirectory.dir("declared/main/sources")
                resourcesDirectory = layout.buildDirectory.dir("declared/main/resources")
            }
            codegen("other") {
                packageName = "example.other"
                outputDirectory = layout.buildDirectory.dir("declared/other/sources")
                resourcesDirectory = layout.buildDirectory.dir("declared/other/resources")
            }
        """.stripIndent()) + """
            tasks.named<GenerateGraphQLTask>("generateGraphQL") {
                outputDirectory.set(layout.buildDirectory.dir("actual/main/sources"))
                resourcesDirectory.set(layout.buildDirectory.dir("actual/main/resources"))
            }
            tasks.named<GenerateGraphQLTask>("generateOtherGraphQL") {
                outputDirectory.set(layout.buildDirectory.dir("actual/other/sources"))
                resourcesDirectory.set(layout.buildDirectory.dir("actual/other/resources"))
            }
        """.stripIndent()
    }

    private String contents(String path) {
        Files.readString(project.resolve(path))
    }

    @Unroll
    def "a late protected #outputKind path fails before build-cache restoration and preserves its input on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', cacheBuild(outputProperty))

        when:
        def first = build(gradle, 'generateGraphQL', '-PtargetOutput=build/generated/first')
        def relocated = build(gradle, 'generateGraphQL', '-PtargetOutput=build/generated/relocated')

        then:
        first.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        relocated.task(':generateGraphQL').outcome == TaskOutcome.FROM_CACHE

        when:
        write(sentinelPath, SENTINEL)
        def guarded = buildAndFail(gradle, 'generateGraphQL', "-PtargetOutput=$targetOutput")

        then:
        guarded.output.contains(guardDiagnostic)
        guarded.output.contains("graphqlTools.codegen.$outputProperty")
        contents(sentinelPath) == SENTINEL

        where:
        [gradle, outputKind, outputProperty, targetOutput, sentinelPath, guardDiagnostic] << GRADLE_VERSIONS.collectMany { version ->
            [
                    [version, 'source', 'outputDirectory', 'src/main/java', 'src/main/java/Hand.java',
                     SOURCE_OUTPUT_GUARD],
                    [version, 'resource', 'resourcesDirectory', 'src/test/resources', 'src/test/resources/keep.txt',
                     TEST_RESOURCES_OUTPUT_GUARD]
            ]
        }
    }

    @Unroll
    def "an output containing another spec's #inputKind directory fails before it is deleted on Gradle #gradle"() {
        given:
        settings()
        schema()
        write("$schemaDirectory/schema.graphqls", OTHER_SCHEMA)
        write("$operationsDirectory/Keep.graphql", OTHER_OPERATIONS)
        write('build.gradle.kts', kotlinBuild("""
            codegen {
                packageName = "example"
                outputDirectory = layout.projectDirectory.dir("src/fixtures/other")
            }
            codegen("other") {
                mode = Mode.CLIENT
                packageName = "example.other"
                schemaDirs.from("$schemaDirectory")
                client { operations { dirs.from("$operationsDirectory") } }
            }
        """.stripIndent()))

        when:
        def guarded = buildAndFail(gradle, 'generateGraphQL')

        then:
        guarded.output.contains("the $inputKind directory of the spec 'other'")
        guarded.output.contains(protectedDirectory)
        guarded.output.contains('graphqlTools.codegen.outputDirectory')
        contents("$schemaDirectory/schema.graphqls") == OTHER_SCHEMA
        contents("$operationsDirectory/Keep.graphql") == OTHER_OPERATIONS

        where:
        [gradle, inputKind, schemaDirectory, operationsDirectory, protectedDirectory] << GRADLE_VERSIONS.collectMany { version ->
            [
                    [version, 'schema', 'src/fixtures/other/schema', 'src/outside/operations', 'src/fixtures/other/schema'],
                    [version, 'operation', 'src/outside/schema', 'src/fixtures/other/operations', 'src/fixtures/other/operations']
            ]
        }
    }

    @Unroll
    def "a custom source root declared #setup remains protected when it is also generated output on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle', standardGroovyBuild("codegen { packageName = 'example' }"))

        when:
        def ordinary = build(gradle, 'generateGraphQL')

        then:
        ordinary.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        when:
        write('build.gradle', customRootGroovyBuild(beforePlugin))
        write('src/custom/java/Hand.java', SENTINEL)
        def help = build(gradle, 'help', CONFIGURATION_CACHE)

        then:
        help.task(':help').outcome == TaskOutcome.SUCCESS
        contents('src/custom/java/Hand.java') == SENTINEL

        when:
        def guarded = buildAndFail(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def reused = buildAndFail(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        guarded.output.contains(CUSTOM_SOURCE_OUTPUT_GUARD)
        guarded.output.contains('graphqlTools.codegen.outputDirectory')
        reused.output.contains('Reusing configuration cache')
        !cacheProblems(guarded)
        !cacheProblems(reused)
        contents('src/custom/java/Hand.java') == SENTINEL

        where:
        [setup, beforePlugin, gradle] << GRADLE_VERSIONS.collectMany { version ->
            [
                    ['before GraphQL plugin application', true, version],
                    ['after GraphQL plugin application', false, version]
            ]
        }
    }

    @Unroll
    def "an output nested under a custom source root fails before its files are deleted on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle', customRootGroovyBuild(false, 'src/custom/java/generated'))
        write('src/custom/java/generated/Hand.java', SENTINEL)

        when:
        def guarded = buildAndFail(gradle, 'generateGraphQL')

        then:
        guarded.output.contains('overlaps the source root src/custom/java')
        guarded.output.contains('graphqlTools.codegen.outputDirectory')
        contents('src/custom/java/generated/Hand.java') == SENTINEL

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a generated output cannot contain another spec's actual task-level #actualKind output on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', siblingActualOverrideBuild(taskProperty))
        write(sentinelPath, SENTINEL)
        def help = build(gradle, 'help', CONFIGURATION_CACHE)

        when:
        def guarded = buildAndFail(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def reused = buildAndFail(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        help.task(':help').outcome == TaskOutcome.SUCCESS
        guarded.output.contains("overlaps the actual $actualKind output directory of the spec 'other'")
        guarded.output.contains('graphqlTools.codegen.outputDirectory')
        reused.output.contains('Reusing configuration cache')
        !cacheProblems(help)
        !cacheProblems(guarded)
        !cacheProblems(reused)
        contents(sentinelPath) == SENTINEL

        where:
        [gradle, taskProperty, actualKind, sentinelPath] << GRADLE_VERSIONS.collectMany { version ->
            [
                    [version, 'outputDirectory', 'source', 'build/actual/main-output/other/Hand.java'],
                    [version, 'resourcesDirectory', 'resource', 'build/actual/main-output/other/keep.txt']
            ]
        }
    }

    @Unroll
    def "disjoint actual task output overrides remain valid on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', disjointActualOverridesBuild())

        when:
        def generated = build(gradle, 'generateGraphQL')

        then:
        generated.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        !snapshot('build/actual/main/sources').isEmpty()

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a source root added in a later afterEvaluate callback is guarded before output cleanup on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', "import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask\n\n" + kotlinBuild() + '''
            afterEvaluate {
                val extra = sourceSets.create("extra")
                extra.java.srcDir("src/extra/java")
                tasks.named<GenerateGraphQLTask>("generateGraphQL") {
                    outputDirectory.set(layout.projectDirectory.dir(providers.gradleProperty("targetOutput").get()))
                }
            }
        '''.stripIndent())
        write('src/extra/java/Hand.java', SENTINEL)

        when:
        def guarded = buildAndFail(gradle, 'generateGraphQL', '-PtargetOutput=src/extra/java')

        then:
        guarded.output.contains("The output directory of the spec 'main' (src/extra/java) is the source root of source set 'extra' src/extra/java.")
        guarded.output.contains('graphqlTools.codegen.outputDirectory')
        contents('src/extra/java/Hand.java') == SENTINEL

        when:
        def disjoint = build(gradle, 'generateGraphQL', '-PtargetOutput=build/generated/safe')

        then:
        disjoint.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        contents('src/extra/java/Hand.java') == SENTINEL

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a schema directory configured in a later afterEvaluate callback is protected on Gradle #gradle"() {
        given:
        settings()
        write('build/schema-staging/schema/schema.graphqls', OTHER_SCHEMA)
        write('build.gradle.kts', kotlinBuild() + '''
            afterEvaluate {
                graphqlTools.codegen {
                    outputDirectory.set(layout.buildDirectory.dir("schema-staging"))
                    schemaDirs.from(layout.buildDirectory.dir("schema-staging/schema"))
                }
            }
        '''.stripIndent())

        when:
        def guarded = buildAndFail(gradle, 'generateGraphQL')

        then:
        guarded.output.contains("The output directory of the spec 'main' (build/schema-staging) holds the schema directory build/schema-staging/schema. Set graphqlTools.codegen.outputDirectory to a directory that only the task writes to, for example build/generated/sources/graphqlTools/main.")
        contents('build/schema-staging/schema/schema.graphqls') == OTHER_SCHEMA

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a spec created in a later afterEvaluate callback generates and protects its actual output on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', 'import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask\n\n' + kotlinBuild('''
            codegen {
                packageName = "example"
            }
        ''') + '''
            afterEvaluate {
                graphqlTools.codegen("late") {
                    packageName.set("example.late")
                    outputDirectory.set(layout.buildDirectory.dir("declared/late/sources"))
                    resourcesDirectory.set(layout.buildDirectory.dir("declared/late/resources"))
                }
                tasks.named<GenerateGraphQLTask>("generateLateGraphQL") {
                    outputDirectory.set(layout.buildDirectory.dir("actual/late"))
                }
                tasks.named<GenerateGraphQLTask>("generateGraphQL") {
                    outputDirectory.set(layout.buildDirectory.dir(providers.gradleProperty("mainOutput").getOrElse("safe/main")))
                }
            }
        '''.stripIndent())

        when:
        def generated = build(gradle, 'generateLateGraphQL')

        then:
        generated.task(':generateLateGraphQL').outcome in [TaskOutcome.SUCCESS, TaskOutcome.FROM_CACHE]
        exists('build/actual/late/example/late/model/Book.java')

        when:
        write('build/actual/late/Hand.java', SENTINEL)
        def guarded = buildAndFail(gradle, 'generateGraphQL', '-PmainOutput=actual')

        then:
        guarded.output.contains("The output directory of the spec 'main' (build/actual) overlaps the actual source output directory of the spec 'late' (build/actual/late). Set graphqlTools.codegen.outputDirectory to a directory that only the task writes to, for example build/generated/sources/graphqlTools/main.")
        contents('build/actual/late/Hand.java') == SENTINEL

        where:
        gradle << GRADLE_VERSIONS
    }
}

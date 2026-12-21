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

/** The type mappings and version stamp of all publishing codegen specs become one module resource. */
class MergedTypeMappingsFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String MAPPINGS = 'META-INF/micronaut-graphql-tools/type-mappings.properties'
    private static final String VERSION_STAMP = 'META-INF/micronaut-graphql-tools/codegen.properties'

    private void mappedSpecs(String alphaMoney = 'example.shared.Money', String zetaMoney = 'example.shared.Money') {
        settings()
        write('alpha/schema/schema.graphqls', '''type Query {
  alpha: Alpha
}

type Alpha {
  money: Money!
}

scalar Money
''')
        write('zeta/schema/schema.graphqls', '''type Query {
  zeta: Zeta
}

type Zeta {
  money: Money!
}

scalar Money
''')
        write('build.gradle.kts', kotlinBuild("""
            codegen("zeta") {
                packageName = "example.zeta"
                modelPackage = "example.zeta.types"
                schemaDirs.from("zeta/schema")
                scalars {
                    register("Money") { type = "${zetaMoney}" }
                }
                publishTypeMappings = providers.environmentVariable("PUBLISH_GRAPHQL").map { it.toBoolean() }.orElse(true)
            }
            codegen("alpha") {
                packageName = "example.alpha"
                modelPackage = "example.alpha.types"
                schemaDirs.from("alpha/schema")
                scalars {
                    register("Money") { type = "${alphaMoney}" }
                }
            }
        """.stripIndent()))
    }

    def "two specs publish one sorted mapping file and one version stamp on Gradle #gradle"() {
        given:
        mappedSpecs()

        when:
        def result = runner(gradle, 'processResources', CONFIGURATION_CACHE)
                .withEnvironment(System.getenv() + [PUBLISH_GRAPHQL: 'true'])
                .build()

        then:
        outcome(result, ':generateAlphaGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':generateZetaGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':mergeGraphQLResources') == TaskOutcome.SUCCESS
        outcome(result, ':processResources') == TaskOutcome.SUCCESS
        project.resolve("build/resources/main/$MAPPINGS").text == '''# The GraphQL types of this module and the classes they map to.
Alpha=example.alpha.types.Alpha
Money=example.shared.Money
Zeta=example.zeta.types.Zeta
'''
        new File(project.toFile(), 'build/resources/main/META-INF/micronaut-graphql-tools').listFiles()
                .findAll { it.isFile() && it.name.endsWith('.properties') }.size() == 2
        project.resolve("build/resources/main/$VERSION_STAMP").text.contains("version=$VERSION\n")

        when: 'the same build reuses the configuration and task results'
        def reused = runner(gradle, 'processResources', CONFIGURATION_CACHE)
                .withEnvironment(System.getenv() + [PUBLISH_GRAPHQL: 'true'])
                .build()

        then:
        reused.output.contains('Reusing configuration cache')
        outcome(reused, ':mergeGraphQLResources') == TaskOutcome.UP_TO_DATE

        when: 'one spec stops publishing'
        def onePublisher = runner(gradle, 'mergeGraphQLResources', CONFIGURATION_CACHE)
                .withEnvironment(System.getenv() + [PUBLISH_GRAPHQL: 'false'])
                .build()

        then:
        outcome(onePublisher, ':mergeGraphQLResources') == TaskOutcome.SUCCESS
        project.resolve("build/generated/resources/graphqlTools-module/$MAPPINGS").text.contains('Alpha=example.alpha.types.Alpha')
        project.resolve("build/generated/resources/graphqlTools-module/$MAPPINGS").text.contains('Money=example.shared.Money')
        !project.resolve("build/generated/resources/graphqlTools-module/$MAPPINGS").text.contains('Zeta=')
        exists("build/generated/resources/graphqlTools-module/$VERSION_STAMP")

        where:
        gradle << GRADLE_VERSIONS
    }

    def "two specs in one build leave one stamp with the version once and the packages of both on Gradle #gradle"() {
        given:
        mappedSpecs()

        when:
        runner(gradle, 'processResources', CONFIGURATION_CACHE)
                .withEnvironment(System.getenv() + [PUBLISH_GRAPHQL: 'true'])
                .build()

        then:
        project.resolve("build/resources/main/$VERSION_STAMP").text ==
                "# The version of the generator that wrote the code of this module.\nversion=$VERSION\npackages=example.alpha.types,example.zeta.types\n"

        when: 'one spec stops publishing, so its packages leave the stamp'
        runner(gradle, 'processResources', CONFIGURATION_CACHE)
                .withEnvironment(System.getenv() + [PUBLISH_GRAPHQL: 'false'])
                .build()

        then:
        project.resolve("build/resources/main/$VERSION_STAMP").text ==
                "# The version of the generator that wrote the code of this module.\nversion=$VERSION\npackages=example.alpha.types\n"

        where:
        gradle << GRADLE_VERSIONS
    }

    def "conflicting type mappings fail with both spec names and classes on Gradle #gradle"() {
        given:
        mappedSpecs('example.alpha.Money', 'example.zeta.Money')

        when:
        def result = runner(gradle, 'processResources')
                .withEnvironment(System.getenv() + [PUBLISH_GRAPHQL: 'true'])
                .buildAndFail()

        then:
        result.output.contains("The specs 'alpha' and 'zeta' map GraphQL type 'Money'")
        result.output.contains("'example.alpha.Money' and 'example.zeta.Money'")

        where:
        gradle << GRADLE_VERSIONS
    }

    def "direct generation refuses to delete an ancestor of the merged resources directory on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', "import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask\n\n" +
                kotlinBuild('codegen { packageName = "example" }') + '''
            afterEvaluate {
                tasks.named<GenerateGraphQLTask>("generateGraphQL") {
                    outputDirectory.set(layout.buildDirectory.dir("generated/resources"))
                    resourcesDirectory.set(layout.buildDirectory.dir("generated/other-resources/main"))
                }
            }
        ''')
        write('build/generated/resources/keep.txt', 'keep\n')

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('overlaps the merged GraphQL resources directory')
        project.resolve('build/generated/resources/keep.txt').text == 'keep\n'

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the merge task preserves a disabled spec resource directory inside its output on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', "import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask\n\n" + kotlinBuild('''
            codegen {
                packageName = "example"
                enabled = false
            }
        '''.stripIndent()) + '''
            afterEvaluate {
                graphqlTools.codegen {
                    resourcesDirectory = layout.buildDirectory.dir("generated/resources/graphqlTools-module/stale")
                }
                tasks.named<GenerateGraphQLTask>("generateGraphQL") {
                    resourcesDirectory.set(layout.buildDirectory.dir("generated/other-resources/main"))
                }
            }
        ''')
        write('build/generated/resources/graphqlTools-module/stale/keep.txt', 'keep\n')

        when:
        def result = buildAndFail(gradle, 'mergeGraphQLResources')

        then:
        result.output.contains('overlaps the merged GraphQL resources directory')
        project.resolve('build/generated/resources/graphqlTools-module/stale/keep.txt').text == 'keep\n'

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the merge task preserves a disabled spec's actual resource output inside its output on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', "import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask\n\n" + kotlinBuild('''
            codegen {
                packageName = "example"
                enabled = false
            }
        '''.stripIndent()) + '''
            afterEvaluate {
                tasks.named<GenerateGraphQLTask>("generateGraphQL") {
                    resourcesDirectory.set(layout.buildDirectory.dir("generated/resources/graphqlTools-module/stale"))
                }
            }
        ''')
        write('build/generated/resources/graphqlTools-module/stale/keep.txt', 'keep\n')

        when:
        def result = buildAndFail(gradle, 'mergeGraphQLResources')

        then:
        result.output.contains('overlaps the merged GraphQL resources directory')
        project.resolve('build/generated/resources/graphqlTools-module/stale/keep.txt').text == 'keep\n'
        result.task(':generateGraphQL') == null
        def mergeTask = result.task(':mergeGraphQLResources')
        mergeTask == null || mergeTask.outcome == TaskOutcome.SKIPPED

        where:
        gradle << GRADLE_VERSIONS
    }
}

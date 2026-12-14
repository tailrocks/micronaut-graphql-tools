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
 * The spec {@code main} exists only when a build configures it: a build with named specs has no task {@code generateGraphQL} and no
 * server runtime dependency, and a build that configures nothing succeeds.
 */
class DefaultSpecFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String REPORT_KTS = '''
        tasks.register("report") {
            val names = configurations.getByName("implementation").allDependencies.map { it.name }
            doLast { println("IMPLEMENTATION=" + names.sorted()) }
        }
    '''

    private static final String REPORT_GROOVY = '''
        tasks.register('report') {
            def names = configurations.implementation.allDependencies.collect { it.name }
            doLast { println('IMPLEMENTATION=' + names.sort()) }
        }
    '''

    private void documents() {
        settings()
        files('src/main/graphql/schema', SCHEMA_FILES)
        files('src/main/graphql/catalog', OPERATIONS)
        files('src/main/graphql/inventory', ['stock.graphql': 'query Stock { authors { id name } }\n'])
    }

    private void kotlinDsl(String specs) {
        write('build.gradle.kts', """
            import io.micronaut.graphql.tools.gradle.options.*

            plugins {
                java
                id("io.micronaut.graphql.tools")
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                codegenSpecs.configureEach { rootContracts.convention(RootContracts.NONE) }
                $specs
            }
            dependencies {
                ${platform('implementation')}
                implementation("io.micronaut.serde:micronaut-serde-jackson")
            }
            $REPORT_KTS
        """.stripIndent())
    }

    private void groovyDsl(String specs) {
        write('build.gradle', """
            import io.micronaut.graphql.tools.gradle.options.*

            plugins {
                id 'java'
                id 'io.micronaut.graphql.tools'
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri('${repository()}') } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                codegenSpecs.configureEach { rootContracts.convention(RootContracts.NONE) }
                $specs
            }
            dependencies {
                implementation platform('io.micronaut.platform:micronaut-platform:$PLATFORM')
                implementation 'io.micronaut.serde:micronaut-serde-jackson'
            }
            $REPORT_GROOVY
        """.stripIndent())
    }

    private static final String ONE_KTS = '''
        codegen("client") {
            mode = Mode.CLIENT
            packageName = "example.client"
            schemaDirs.from("src/main/graphql/schema")
            client {
                operations {
                    dirs.from("src/main/graphql/catalog")
                }
            }
        }
    '''

    private static final String TWO_KTS = '''
        codegen("catalog") {
            mode = Mode.CLIENT
            packageName = "example.catalog"
            schemaDirs.from("src/main/graphql/schema")
            client {
                operations {
                    dirs.from("src/main/graphql/catalog")
                }
            }
        }
        codegen("inventory") {
            mode = Mode.CLIENT
            packageName = "example.inventory"
            publishTypeMappings = false
            schemaDirs.from("src/main/graphql/schema")
            client {
                operations {
                    dirs.from("src/main/graphql/inventory")
                }
            }
        }
    '''

    private static final String ONE_GROOVY = '''
        codegen('client') {
            mode = Mode.CLIENT
            packageName = 'example.client'
            schemaDirs.from('src/main/graphql/schema')
            client {
                operations {
                    dirs.from('src/main/graphql/catalog')
                }
            }
        }
    '''

    private static final String TWO_GROOVY = '''
        codegen('catalog') {
            mode = Mode.CLIENT
            packageName = 'example.catalog'
            schemaDirs.from('src/main/graphql/schema')
            client {
                operations {
                    dirs.from('src/main/graphql/catalog')
                }
            }
        }
        codegen('inventory') {
            mode = Mode.CLIENT
            packageName = 'example.inventory'
            publishTypeMappings = false
            schemaDirs.from('src/main/graphql/schema')
            client {
                operations {
                    dirs.from('src/main/graphql/inventory')
                }
            }
        }
    '''

    private String tasksOf(String gradle) {
        build(gradle, 'tasks', '--all').output
    }

    private String implementationOf(String gradle) {
        build(gradle, 'report', '-q').output
    }

    @Unroll
    def "one named client spec in the #dsl DSL has no generateGraphQL, no server library, and generates and compiles on Gradle #gradle"() {
        given:
        documents()
        dsl == 'Kotlin' ? kotlinDsl(ONE_KTS) : groovyDsl(ONE_GROOVY)

        when:
        def tasks = tasksOf(gradle)
        def implementation = implementationOf(gradle)
        def result = build(gradle, 'compileJava')

        then:
        tasks.contains('generateClientGraphQL')
        !tasks.contains('generateGraphQL')
        !implementation.contains('micronaut-graphql-tools,') && !implementation.contains('micronaut-graphql-tools]')
        implementation.contains('micronaut-graphql-tools-client')
        outcome(result, ':generateClientGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':compileJava') == TaskOutcome.SUCCESS
        exists('build/generated/sources/graphqlTools/client/example/client/model/GetBook.java')

        where:
        [dsl, gradle] << [['Kotlin', 'Groovy'], GRADLE_VERSIONS].combinations()
    }

    @Unroll
    def "two named specs in the #dsl DSL have their own tasks and no generateGraphQL on Gradle #gradle"() {
        given:
        documents()
        dsl == 'Kotlin' ? kotlinDsl(TWO_KTS) : groovyDsl(TWO_GROOVY)

        when:
        def tasks = tasksOf(gradle)
        def implementation = implementationOf(gradle)
        def result = build(gradle, 'compileJava')

        then:
        tasks.contains('generateCatalogGraphQL')
        tasks.contains('generateInventoryGraphQL')
        !tasks.contains('generateGraphQL')
        !implementation.contains('micronaut-graphql-tools,') && !implementation.contains('micronaut-graphql-tools]')
        outcome(result, ':compileJava') == TaskOutcome.SUCCESS

        where:
        [dsl, gradle] << [['Kotlin', 'Groovy'], GRADLE_VERSIONS].combinations()
    }

    @Unroll
    def "a build that applies the plugin and configures nothing succeeds and registers no generation task on Gradle #gradle"() {
        given:
        settings()
        kotlinDsl('')

        when:
        def tasks = tasksOf(gradle)
        def result = build(gradle, 'build')

        then:
        !tasks.contains('generateGraphQL')
        !(tasks =~ /generate\w*GraphQL/)
        result.tasks.every { !(it.path =~ /generate\w*GraphQL/) }

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "codegen of main and codegen with the name main are the same spec, which generates on Gradle #gradle"() {
        given:
        documents()
        kotlinDsl('''
            codegen {
                mode = Mode.CLIENT
                packageName = "example.main"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/catalog")
                    }
                }
            }
            codegen("main") { publishTypeMappings = false }
            tasks.register("names") { val names = graphqlTools.codegenSpecs.names; doLast { println("SPECS=" + names.toList()) } }
        ''')

        when:
        def result = build(gradle, 'names', 'generateGraphQL')

        then:
        result.output.contains('SPECS=[main]')
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        exists('build/generated/sources/graphqlTools/main/example/main/model/GetBook.java')

        where:
        gradle << GRADLE_VERSIONS
    }
}

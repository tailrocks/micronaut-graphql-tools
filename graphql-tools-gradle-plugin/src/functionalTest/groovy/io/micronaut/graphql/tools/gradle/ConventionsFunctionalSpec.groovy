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

import spock.lang.Unroll

/**
 * A spec that sets only the package name has the defaults of the guide as values, which build logic reads without the generator.
 */
class ConventionsFunctionalSpec extends PluginFunctionalSpec {

    private static final String EXPECTED = 'MODE=SERVER\nLANGUAGE=JAVA\nINCLUDES=[**/*.graphqls, **/*.graphql]\nUNMAPPED=ERROR\n'

    @Unroll
    def "the Kotlin DSL reads the defaults of a spec that sets nothing, on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', """
            plugins {
                java
                id("io.micronaut.graphql.tools")
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                addRuntimeDependency = false
                codegen { packageName = "example" }
            }
            tasks.register("report") {
                val spec = graphqlTools.codegenSpecs.named("main")
                val mode = spec.flatMap { it.mode }
                val language = spec.flatMap { it.language }
                val includes = spec.flatMap { it.includes }
                val unmapped = spec.flatMap { it.client.unmappedScalars }
                doLast {
                    println("MODE=" + mode.get())
                    println("LANGUAGE=" + language.get())
                    println("INCLUDES=" + includes.get())
                    println("UNMAPPED=" + unmapped.get())
                }
            }
        """.stripIndent())

        when:
        def result = build(gradle, 'report', '-q')

        then:
        result.output.contains(EXPECTED)

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the Groovy DSL reads the defaults of a spec that sets nothing, on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle', """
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
                codegen { packageName = 'example' }
            }
            tasks.register('report') {
                def spec = graphqlTools.codegenSpecs.named('main')
                def mode = spec.flatMap { it.mode }
                def language = spec.flatMap { it.language }
                def includes = spec.flatMap { it.includes }
                def unmapped = spec.flatMap { it.client.unmappedScalars }
                doLast {
                    println('MODE=' + mode.get())
                    println('LANGUAGE=' + language.get())
                    println('INCLUDES=' + includes.get())
                    println('UNMAPPED=' + unmapped.get())
                }
            }
        """.stripIndent())

        when:
        def result = build(gradle, 'report', '-q')

        then:
        result.output.contains(EXPECTED)

        where:
        gradle << GRADLE_VERSIONS
    }
}

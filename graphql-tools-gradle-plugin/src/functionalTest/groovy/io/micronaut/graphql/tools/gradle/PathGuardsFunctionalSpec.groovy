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

/** The checks that fail a build before the generation task deletes a directory, and the spec name and language checks. */
class PathGuardsFunctionalSpec extends PluginFunctionalSpec {

    private static final String SENTINEL = 'src/main/java/Hand.java'

    private String groovyBuild(String extension, String plugins = "id 'java'") {
        """
            plugins {
                $plugins
                id 'io.micronaut.graphql.tools'
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri('${repository()}') } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                addRuntimeDependency = false
                $extension
            }
        """.stripIndent()
    }

    @Unroll
    def "an output directory that is a source root fails in the Kotlin DSL before anything is deleted on Gradle #gradle"() {
        given:
        settings()
        schema()
        write(SENTINEL, 'class Hand { }')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; outputDirectory = layout.projectDirectory.dir("src/main/java") }'))

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains("The output directory of the spec 'main' (src/main/java)")
        result.output.contains('graphqlTools.codegen.outputDirectory')
        exists(SENTINEL)

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "an output directory that is a source root fails in the Groovy DSL before anything is deleted on Gradle #gradle"() {
        given:
        settings()
        schema()
        write(SENTINEL, 'class Hand { }')
        write('build.gradle', groovyBuild("codegen { packageName = 'example'; outputDirectory = layout.projectDirectory.dir('src/main/java') }"))

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains("The output directory of the spec 'main' (src/main/java)")
        result.output.contains('graphqlTools.codegen.outputDirectory')
        exists(SENTINEL)

        where:
        gradle << GRADLE_VERSIONS
    }

    def "two specs with one output directory fail naming both"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('''
            codegen { packageName = "example"; outputDirectory = layout.buildDirectory.dir("shared") }
            codegen("other") { packageName = "example.other"; outputDirectory = layout.buildDirectory.dir("shared"); publishTypeMappings = false }
        '''))

        when:
        def result = buildAndFail(CURRENT, 'generateGraphQL')

        then:
        result.output.contains("the output directory of the spec 'other'") || result.output.contains("the output directory of the spec 'main'")
        result.output.contains("'main'") && result.output.contains("'other'")
    }

    def "an output directory that contains a schema directory fails"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; outputDirectory = layout.projectDirectory.dir("src/main") }'))

        when:
        def result = buildAndFail(CURRENT, 'generateGraphQL')

        then:
        result.output.contains('holds the schema directory src/main/resources/graphql')
        exists('src/main/resources/graphql/schema.graphqls')
    }

    def "the default directories and a directory below build are accepted"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('''
            codegen { packageName = "example" }
            codegen("other") { packageName = "example.other"; outputDirectory = layout.buildDirectory.dir("custom/out"); publishTypeMappings = false }
        '''))

        when:
        def result = build(CURRENT, 'generateGraphQL', 'generateOtherGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':generateOtherGraphQL').outcome == TaskOutcome.SUCCESS
    }

    @Unroll
    def "the spec name '#name' fails when the spec is created"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild("codegen(\"$name\") { packageName = \"example\" }"))

        when:
        def result = buildAndFail(CURRENT, 'help')

        then:
        result.output.contains("The name of a codegen spec must match [a-z][A-Za-z0-9]*: '$name'.")

        where:
        name << ['My Client', '']
    }

    @Unroll
    def "the language #language without its plugin fails naming the plugin in the Kotlin DSL"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild("codegen { packageName = \"example\"; language = Language.$language }"))

        when:
        def result = buildAndFail(CURRENT, 'generateGraphQL')

        then:
        result.output.contains("The spec 'main' has language $language, but the plugin $plugin is not applied")

        where:
        language | plugin
        'KOTLIN' | 'org.jetbrains.kotlin.jvm'
        'GROOVY' | 'groovy'
    }

    def "the language GROOVY without its plugin fails naming the plugin in the Groovy DSL"() {
        given:
        settings()
        schema()
        write('build.gradle', groovyBuild("codegen { packageName = 'example'; language = io.micronaut.graphql.tools.gradle.options.Language.GROOVY }"))

        when:
        def result = buildAndFail(CURRENT, 'generateGraphQL')

        then:
        result.output.contains("The spec 'main' has language GROOVY, but the plugin groovy is not applied")
    }

    def "a language plugin applied after the graphqlTools block counts"() {
        given:
        settings()
        schema()
        write('build.gradle', groovyBuild("codegen { packageName = 'example'; language = io.micronaut.graphql.tools.gradle.options.Language.GROOVY }")
                + "\napply plugin: 'groovy'\n")

        when:
        def result = build(CURRENT, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
    }
}

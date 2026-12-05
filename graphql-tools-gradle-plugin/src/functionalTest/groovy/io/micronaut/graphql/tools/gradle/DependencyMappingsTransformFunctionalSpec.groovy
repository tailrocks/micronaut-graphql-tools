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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The input of the generation task that carries the dependencies: only the type mappings file of each one, so the jar of a project
 * dependency is not built and a change of a dependency without a change of its mappings file keeps the task up to date.
 */
class DependencyMappingsTransformFunctionalSpec extends PluginFunctionalSpec {

    static final String MAPPINGS = 'META-INF/micronaut-graphql-tools/type-mappings.properties'
    static final String SCHEMA_WITH_MAPPED_TYPES = 'type Query {\n  pet: Pet\n  price: Money\n}\nscalar Money\n'
    static final String RESOURCE = 'build/generated/resources/graphqlTools/main/' + MAPPINGS
    static final String CONFIGURATION_CACHE = '--configuration-cache'

    private void module(String name, String version, Map<String, String> entries) {
        def dir = project.resolve("repo/org/lib/$name/$version")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("$name-${version}.pom"), """<project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion><groupId>org.lib</groupId><artifactId>$name</artifactId><version>$version</version>
        </project>""")
        new ZipOutputStream(Files.newOutputStream(dir.resolve("$name-${version}.jar"))).withCloseable { zip ->
            entries.each { path, text ->
                zip.putNextEntry(new ZipEntry(path))
                zip.write(text.getBytes('UTF-8'))
                zip.closeEntry()
            }
        }
    }

    private void twoProjects(boolean groovyDsl = false) {
        settings()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("lib")\n')
        write('lib/build.gradle.kts', 'plugins { `java-library` }\n')
        write('lib/src/main/resources/' + MAPPINGS, 'Pet=org.lib.Pet\nMoney=org.lib.Money\n')
        schema(SCHEMA_WITH_MAPPED_TYPES)
        if (groovyDsl) {
            write('build.gradle', """
                plugins {
                    id 'java'
                    id 'io.micronaut.graphql.tools'
                }
                repositories {
                    maven { url = uri('${repository()}') }
                    mavenCentral()
                }
                graphqlTools {
                    addRuntimeDependency = false
                    codegen { packageName = 'example' }
                }
                dependencies { implementation project(':lib') }
            """.stripIndent())
        } else {
            write('build.gradle.kts', kotlinBuild() + '\ndependencies { implementation(project(":lib")) }\n')
        }
    }

    private void withExternalModules() {
        twoProjects()
        module('types', '1.0', [(MAPPINGS): 'Pet=org.lib.Pet\nMoney=org.lib.Money\n'])
        module('other', '1.0', ['org/lib/Other.txt': 'one'])
        module('other', '1.1', ['org/lib/Other.txt': 'two'])
        write('lib/src/main/resources/' + MAPPINGS, 'Gadget=org.lib.Gadget\n')
        write('build.gradle.kts', kotlinBuild() + '''
            repositories { maven { url = uri("repo") } }
            val otherVersion = providers.gradleProperty("otherVersion").orElse("1.0")
            dependencies {
                implementation(project(":lib"))
                implementation("org.lib:types:1.0")
                implementation(otherVersion.map { "org.lib:other:$it" })
            }
        ''')
    }

    @Unroll
    def "the dry run of the generation and of the compilation has no jar task of a project dependency on Gradle #gradle in the #dsl DSL"() {
        given:
        twoProjects(dsl == 'Groovy')

        when:
        def generate = build(gradle, 'generateGraphQL', '--dry-run')
        def compile = build(gradle, 'compileJava', '--dry-run')
        def run = build(gradle, 'generateGraphQL')

        then:
        !generate.output.contains(':lib:jar')
        !compile.output.contains(':lib:jar')
        generate.output.contains(':lib:processResources')
        run.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        run.task(':lib:jar') == null
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.lib.Money')

        where:
        [gradle, dsl] << [GRADLE_VERSIONS, ['Kotlin', 'Groovy']].combinations()
    }

    @Unroll
    def "an unrelated dependency keeps the task up to date and a change of a mappings file reruns it on Gradle #gradle"() {
        given:
        withExternalModules()

        expect:
        build(gradle, 'generateGraphQL').task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        when:
        def other = build(gradle, 'generateGraphQL', '-PotherVersion=1.1')

        then:
        other.task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE

        when:
        build(gradle, 'clean')
        def cached = build(gradle, 'generateGraphQL', '-PotherVersion=1.1')

        then:
        cached.task(':generateGraphQL').outcome == TaskOutcome.FROM_CACHE

        when:
        write('lib/src/main/resources/' + MAPPINGS, 'Gadget=org.other.Gadget\n')
        def own = build(gradle, 'generateGraphQL')

        then:
        own.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        when:
        module('types', '1.0', [(MAPPINGS): 'Pet=org.lib.Pet\nMoney=org.changed.Money\n'])
        def external = build(gradle, 'generateGraphQL')

        then:
        external.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.changed.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the configuration cache stores the entry and reuses it on Gradle #gradle"() {
        given:
        withExternalModules()

        when:
        def first = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def second = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        first.output.contains('Configuration cache entry stored')
        second.output.contains('Reusing configuration cache')
        second.task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE

        when:
        write('lib/src/main/resources/' + MAPPINGS, 'Gadget=org.other.Gadget\n')
        def changed = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        changed.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a runtime-only project dependency is not read on Gradle #gradle"() {
        given:
        twoProjects()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("rt")\n')
        write('rt/build.gradle.kts', 'plugins { `java-library` }\n')
        write('rt/src/main/resources/' + MAPPINGS, 'Pet=org.runtime.Pet\n')
        write('lib/build.gradle.kts', 'plugins { `java-library` }\ndependencies { runtimeOnly(project(":rt")) }\n')
        write('lib/src/main/resources/' + MAPPINGS, 'Money=org.lib.Money\n')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappings.put("Pet", "org.app.Pet") }')
                + '\ndependencies { implementation(project(":lib")) }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':rt:processResources') == null
        !Files.readString(project.resolve(RESOURCE)).contains('org.runtime.Pet')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "with typeMappingsFromDependencies off no dependency task runs on Gradle #gradle"() {
        given:
        twoProjects()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappingsFromDependencies = false; typeMappings.put("Pet", "a.Pet"); scalars { register("Money") { type = "a.Money" } } }')
                + '\ndependencies { implementation(project(":lib")) }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':lib:processResources') == null
        result.task(':lib:jar') == null

        where:
        gradle << GRADLE_VERSIONS
    }
}

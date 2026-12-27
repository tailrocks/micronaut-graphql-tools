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

import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The type mappings file of a compile-time dependency: the plugin gives the generator its dependency jars, so mapped types need no
 * typeMappings entry, and it writes the mappings file of the module into a resource directory of the main source set.
 */
class DependencyMappingsFunctionalSpec extends PluginFunctionalSpec {

    static final String MAPPINGS = 'META-INF/micronaut-graphql-tools/type-mappings.properties'
    static final String SCHEMA_WITH_MAPPED_TYPES = 'type Query {\n  pet: Pet\n  price: Money\n}\nscalar Money\n'
    static final String RESOURCE = 'build/generated/resources/graphqlTools/main/' + MAPPINGS

    private void jar(String path, String mappings) {
        def file = project.resolve(path)
        Files.createDirectories(file.parent)
        new ZipOutputStream(Files.newOutputStream(file)).withCloseable { zip ->
            zip.putNextEntry(new ZipEntry(MAPPINGS))
            zip.write(mappings.getBytes('UTF-8'))
            zip.closeEntry()
        }
    }

    private String buildScript(String extension = 'codegen { packageName = "example" }') {
        kotlinBuild(extension) + '\ndependencies { implementation(files("libs/types.jar")) }\n'
    }

    def "a type that a dependency jar maps needs no typeMappings entry, and the module's own file is a resource on Gradle #gradle"() {
        given:
        settings()
        schema(SCHEMA_WITH_MAPPED_TYPES)
        jar('libs/types.jar', 'Pet=org.lib.Pet\nMoney=org.lib.Money\n')
        write('build.gradle.kts', buildScript())

        when:
        def result = build(gradle, 'processResources')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.lib.Money')
        exists('build/resources/main/' + MAPPINGS)

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a change in a dependency's mappings reruns the task and an unchanged build is up to date on Gradle #gradle"() {
        given:
        settings()
        schema(SCHEMA_WITH_MAPPED_TYPES)
        jar('libs/types.jar', 'Pet=org.lib.Pet\nMoney=org.lib.Money\n')
        write('build.gradle.kts', buildScript())

        expect:
        build(gradle, 'generateGraphQL').task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        build(gradle, 'generateGraphQL').task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE

        when:
        jar('libs/types.jar', 'Pet=org.lib.Pet\nMoney=org.other.Money\n')
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.other.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "with typeMappingsFromDependencies off the dependencies are not read on Gradle #gradle"() {
        given:
        settings()
        schema(SCHEMA_WITH_MAPPED_TYPES)
        jar('libs/types.jar', 'Pet=org.lib.Pet\nMoney=org.lib.Money\n')
        write('build.gradle.kts', buildScript('codegen { packageName = "example"; typeMappingsFromDependencies = false }'))

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('[unknown-type]')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the mappings file of a project dependency is read on Gradle #gradle"() {
        given:
        settings()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("lib")\n')
        write('lib/build.gradle.kts', 'plugins { `java-library` }\n')
        write('lib/src/main/resources/' + MAPPINGS, 'Pet=org.lib.Pet\nMoney=org.lib.Money\n')
        schema(SCHEMA_WITH_MAPPED_TYPES)
        write('build.gradle.kts', kotlinBuild() + '\ndependencies { implementation(project(":lib")) }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':lib:jar') == null
        result.task(':lib:processResources').outcome in [TaskOutcome.SUCCESS, TaskOutcome.NO_SOURCE]
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.lib.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "compile-time transitive mappings are read and runtime-only mappings are not on Gradle #gradle"() {
        given:
        settings()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("lib")\n')
        write('lib/build.gradle.kts', '''
            plugins { `java-library` }
            dependencies {
                api(files("libs/compile-types.jar"))
                runtimeOnly(files("libs/runtime-types.jar"))
            }
        '''.stripIndent())
        jar('lib/libs/compile-types.jar', 'Money=org.compile.Money\n')
        jar('lib/libs/runtime-types.jar', 'Coin=org.runtime.Coin\n')
        schema('''
            type Query {
              money: Money
              coin: Coin
            }
            scalar Money
            scalar Coin
        '''.stripIndent())
        write('src/main/graphql/operations/prices.graphql', 'query Prices { money coin }\n')
        write('build.gradle.kts', kotlinBuild('codegen { mode = Mode.CLIENT; packageName = "example"; client { unmappedScalars = UnmappedScalars.OBJECT; operations { dirs.from("src/main/graphql/operations") } } }')
                + '\ndependencies { implementation(project(":lib")) }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        generatedText().contains('org.compile.Money')
        !generatedText().contains('org.runtime.Coin')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the configuration cache stores and reuses a build with the file dependency #dependency on Gradle #gradle"() {
        given:
        settings()
        schema(SCHEMA_WITH_MAPPED_TYPES)
        jar('libs/types.jar', 'Pet=org.lib.Pet\nMoney=org.lib.Money\n')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappings.put("Pet", "org.app.Pet"); scalars { register("Money") { type = "org.app.Money" } } }')
                + "\ndependencies { implementation($dependency) }\n")

        when:
        def first = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def second = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        first.output.contains('Configuration cache entry stored')
        second.output.contains('Reusing configuration cache')
        second.task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE

        where:
        [dependency, gradle] << [['files("libs/types.jar")', 'localGroovy()', 'gradleApi()'], GRADLE_VERSIONS].combinations()
    }

    private String generatedText() {
        def root = project.resolve('build/generated/sources/graphqlTools')
        Files.walk(root).withCloseable { paths ->
            paths.filter { it.toString().endsWith('.java') }.collect { Files.readString(it) }.join('\n')
        }
    }
}

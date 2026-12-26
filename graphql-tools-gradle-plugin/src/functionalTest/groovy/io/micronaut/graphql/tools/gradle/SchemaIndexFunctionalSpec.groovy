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

import java.util.zip.ZipFile

/**
 * The schema index of a native image (#1638): with a native image plugin applied, the plugin writes
 * META-INF/micronaut-graphql-tools/schema-index.txt for the schema files and adds it to the resources, so that a default setup
 * starts as a native image without a hand-written task. The native image plugins are stood in for by a build-script plugin that
 * has their ids, because the scenarios assert the wiring, not a native build.
 */
class SchemaIndexFunctionalSpec extends PluginFunctionalSpec {

    private static final String INDEX = 'build/resources/main/META-INF/micronaut-graphql-tools/schema-index.txt'
    private static final String HEADER = '# GraphQL schema files, one classpath path per line\n'

    /** A plugin with the ids of the native image plugins, in the buildSrc of the sample. */
    private void nativeStub() {
        write('buildSrc/build.gradle.kts', '''
            plugins { `java-gradle-plugin` }
            gradlePlugin {
                plugins {
                    listOf("org.graalvm.buildtools.native", "io.micronaut.graalvm", "io.micronaut.application").forEach { pluginId ->
                        register(pluginId) {
                            id = pluginId
                            implementationClass = "stub.NativeStub"
                        }
                    }
                }
            }
        '''.stripIndent())
        write('buildSrc/src/main/java/stub/NativeStub.java', '''
            package stub;
            public class NativeStub implements org.gradle.api.Plugin<org.gradle.api.Project> {
                public void apply(org.gradle.api.Project project) { }
            }
        '''.stripIndent())
    }

    private String indexed(String plugins = 'id("org.graalvm.buildtools.native")', String extension = '') {
        kotlinBuild(extension, "java\n$plugins")
    }

    def "the default schema folder is indexed into the resources and the jar when #nativePlugin is applied on Gradle #gradle"() {
        given:
        settings()
        nativeStub()
        schema()
        schema('type Extra { id: ID! }\n', 'src/main/resources/graphql/nested/extra.graphqls')
        schema('query Q { book(id: 1) { id } }\n', 'src/main/resources/graphql/operations.graphql')
        schema('type Other { id: ID! }\n', 'src/main/resources/other/other.graphqls')
        write('build.gradle.kts', indexed("id(\"$nativePlugin\")"))

        when:
        def result = build(gradle, 'jar')

        then:
        result.task(':graphqlSchemaIndex').outcome.name() == 'SUCCESS'
        result.task(':processResources').outcome.name() == 'SUCCESS'
        project.resolve(INDEX).text == HEADER + 'graphql/nested/extra.graphqls\ngraphql/schema.graphqls\n'
        new ZipFile(project.resolve('build/libs/sample.jar').toFile()).withCloseable { jar ->
            jar.getInputStream(jar.getEntry('META-INF/micronaut-graphql-tools/schema-index.txt')).text ==
                    HEADER + 'graphql/nested/extra.graphqls\ngraphql/schema.graphqls\n'
        }

        where:
        [gradle, nativePlugin] << [GRADLE_VERSIONS,
                                   ['org.graalvm.buildtools.native', 'io.micronaut.graalvm', 'io.micronaut.application']].combinations()
    }

    def "the order of the plugins does not matter, and the task is up to date, stays so when a schema file is edited, and reruns for a new schema file"() {
        given:
        settings()
        nativeStub()
        schema()
        write('build.gradle.kts', """
            plugins {
                id("org.graalvm.buildtools.native")
                java
                id("io.micronaut.graphql.tools")
            }
            repositories { mavenCentral() }
            graphqlTools { addRuntimeDependency = false }
        """.stripIndent())

        when:
        def first = build(CURRENT, 'processResources')
        def second = build(CURRENT, 'processResources')
        schema('type Edited { id: ID! }\n')
        def edited = build(CURRENT, 'processResources')
        schema('type Extra { id: ID! }\n', 'src/main/resources/graphql/extra.graphqls')
        def third = build(CURRENT, 'processResources')

        then:
        first.task(':graphqlSchemaIndex').outcome.name() == 'SUCCESS'
        second.task(':graphqlSchemaIndex').outcome.name() == 'UP_TO_DATE'
        edited.task(':graphqlSchemaIndex').outcome.name() == 'UP_TO_DATE'
        third.task(':graphqlSchemaIndex').outcome.name() == 'SUCCESS'
        project.resolve(INDEX).text == HEADER + 'graphql/extra.graphqls\ngraphql/schema.graphqls\n'
    }

    def "schema files that another task writes into a resource directory are indexed, with the configuration cache #cache"() {
        given:
        settings()
        nativeStub()
        write('build.gradle.kts', indexed('id("org.graalvm.buildtools.native")', '''
            codegen { packageName = "example"; schemaDirs.from(writeSchema.flatMap { it.out.map { directory -> directory.dir("graphql") } }) }
        ''').replace('repositories {', '''
            abstract class WriteSchema : DefaultTask() {
                @get:OutputDirectory abstract val out: DirectoryProperty
                @TaskAction fun write() {
                    out.file("graphql/schema.graphqls").get().asFile.apply { parentFile.mkdirs(); writeText("type Query { a: String }") }
                }
            }
            val writeSchema = tasks.register<WriteSchema>("writeSchema") { out.set(layout.buildDirectory.dir("written")) }
            sourceSets.main { resources.srcDir(writeSchema.flatMap { it.out }) }
            repositories {'''))
        def arguments = ['processResources'] + (cache == 'on' ? [CONFIGURATION_CACHE] : [])

        when:
        build(CURRENT, *arguments)
        def second = build(CURRENT, *arguments)

        then:
        project.resolve(INDEX).text == HEADER + 'graphql/schema.graphqls\n'
        second.task(':graphqlSchemaIndex').outcome.name() == 'UP_TO_DATE'
        !cacheProblems(second)

        where:
        cache << ['off', 'on']
    }

    def "the configuration cache stores the task and reuses it"() {
        given:
        settings()
        nativeStub()
        schema()
        write('build.gradle.kts', indexed())

        when:
        def first = build(CURRENT, 'processResources', '--configuration-cache')
        project.resolve('build').toFile().deleteDir()
        def second = build(CURRENT, 'processResources', '--configuration-cache')

        then:
        first.output.contains('Configuration cache entry stored')
        second.output.contains('Reusing configuration cache')
        project.resolve(INDEX).text == HEADER + 'graphql/schema.graphqls\n'
    }

    def "graphqlTools.schemaDirs names the folder that is indexed, relative to its resource root"() {
        given:
        settings()
        nativeStub()
        schema(SCHEMA, 'src/main/resources/schemas/books/book.graphqls')
        schema(SCHEMA, 'src/main/resources/graphql/ignored.graphqls')
        schema(SCHEMA, 'elsewhere/not-a-resource.graphqls')
        write('build.gradle.kts', indexed('id("org.graalvm.buildtools.native")',
                'schemaDirs.from("src/main/resources/schemas", "elsewhere")'))

        when:
        build(CURRENT, 'processResources')

        then:
        project.resolve(INDEX).text == HEADER + 'schemas/books/book.graphqls\n'
    }

    def "a project without schema files gets no index"() {
        given:
        settings()
        nativeStub()
        write('src/main/resources/application.properties', 'a=b\n')
        write('build.gradle.kts', indexed())

        when:
        def result = build(CURRENT, 'processResources')

        then:
        result.task(':graphqlSchemaIndex').outcome.name() == 'SUCCESS'
        !exists(INDEX)
        exists('build/resources/main/application.properties')
    }

    def "no native image plugin, no index task"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild())

        when:
        def result = build(CURRENT, 'processResources')

        then:
        result.task(':graphqlSchemaIndex') == null
        !exists(INDEX)
    }

    def "writeSchemaIndex = false switches the task off"() {
        given:
        settings()
        nativeStub()
        schema()
        write('build.gradle.kts', indexed('id("org.graalvm.buildtools.native")', 'writeSchemaIndex = false'))

        when:
        def result = build(CURRENT, 'processResources')

        then:
        result.task(':graphqlSchemaIndex') == null
        !exists(INDEX)
    }

    def "a checked-in index is the only index, and the plugin adds none, on Gradle #gradle"() {
        given:
        settings()
        nativeStub()
        schema()
        write('src/main/resources/META-INF/micronaut-graphql-tools/schema-index.txt', '# checked in\ngraphql/schema.graphqls\n')
        write('build.gradle.kts', indexed())

        when:
        def result = build(gradle, 'jar')

        then:
        result.task(':graphqlSchemaIndex') == null
        result.task(':processResources').outcome.name() == 'SUCCESS'
        !exists('build/generated/resources/graphqlSchemaIndex')
        project.resolve(INDEX).text == '# checked in\ngraphql/schema.graphqls\n'

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the hand-written graphqlSchemaIndex task of the guide keeps working and stays the only index on Gradle #gradle"() {
        given:
        settings()
        nativeStub()
        schema()
        write('build.gradle.kts', indexed() + '''
            val schemaIndex = tasks.register("graphqlSchemaIndex") {
                val schemaFiles = fileTree("src/main/resources") { include("graphql/**/*.graphqls") }
                val output = layout.buildDirectory.dir("generated/graphql-index")
                inputs.files(schemaFiles).withPathSensitivity(PathSensitivity.RELATIVE)
                outputs.dir(output)
                doLast {
                    val index = output.get().file("META-INF/micronaut-graphql-tools/schema-index.txt").asFile
                    index.parentFile.mkdirs()
                    index.writeText(schemaFiles.files.map { "graphql/" + it.relativeTo(file("src/main/resources/graphql")).invariantSeparatorsPath }
                        .sorted().joinToString("\\n", prefix = "# GraphQL schema files\\n", postfix = "\\n"))
                }
            }
            sourceSets.main { resources.srcDir(schemaIndex) }
        ''')

        when:
        def result = build(gradle, 'jar')

        then:
        result.task(':graphqlSchemaIndex').outcome.name() == 'SUCCESS'
        !exists('build/generated/resources/graphqlSchemaIndex')
        project.resolve(INDEX).text == '# GraphQL schema files\ngraphql/schema.graphqls\n'

        where:
        gradle << GRADLE_VERSIONS
    }
}

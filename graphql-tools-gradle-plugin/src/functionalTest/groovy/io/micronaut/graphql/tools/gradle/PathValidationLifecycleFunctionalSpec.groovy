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
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class PathValidationLifecycleFunctionalSpec extends ClientProjectsFunctionalSpec {

    @TempDir
    Path workspaceRepository

    @Unroll
    def "Java applied after the plugin on an evaluated child wires generated roots on Gradle #gradle"() {
        given:
        settings()
        write('settings.gradle.kts', pluginRepositories() + 'rootProject.name = "lifecycle"\ninclude("child")\n')
        write('child/build.gradle.kts', '')
        schema(SCHEMA, 'child/src/main/resources/graphql/schema.graphqls')
        write('build.gradle.kts', """
            import io.micronaut.graphql.tools.gradle.GraphQLToolsExtension
            import io.micronaut.graphql.tools.gradle.options.RootContracts
            import org.gradle.api.plugins.JavaPluginExtension

            plugins { id("io.micronaut.graphql.tools") apply false }
            evaluationDependsOn(":child")
            val child = project(":child")
            check(child.state.executed)
            child.pluginManager.apply("io.micronaut.graphql.tools")
            child.repositories { exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }; mavenCentral() }
            child.extensions.configure<GraphQLToolsExtension> {
                addRuntimeDependency.set(false)
                codegen {
                    packageName.set("example")
                    rootContracts.set(RootContracts.NONE)
                }
            }
            child.pluginManager.apply("java")
            val java = child.extensions.getByType<JavaPluginExtension>()
            java.withSourcesJar()
            val main = java.sourceSets.getByName("main")
            check(child.layout.buildDirectory.dir("generated/sources/graphqlTools/main").get().asFile in main.java.srcDirs)
            check(child.layout.buildDirectory.dir("generated/resources/graphqlTools-module").get().asFile in main.resources.srcDirs)
        """.stripIndent())

        when:
        def result = build(gradle, ':child:sourcesJar', ':child:processResources', '--no-build-cache')

        then:
        result.task(':child:generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':child:mergeGraphQLResources').outcome == TaskOutcome.SUCCESS
        exists('child/build/generated/sources/graphqlTools/main/example/model/Book.java')
        new ZipFile(project.resolve('child/build/libs/child-sources.jar').toFile()).withCloseable { jar ->
            jar.getEntry('example/model/Book.java') != null
        }

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "plugin applied to an evaluated child generates output on Gradle #gradle"() {
        given:
        settings()
        def processorRepository = stubProcessorRepository()
        write('settings.gradle.kts', pluginRepositories() + 'rootProject.name = "lifecycle"\ninclude("child")\n')
        write('child/build.gradle.kts', """
            plugins { java }
            dependencies { annotationProcessor("io.micronaut.graphql.tools:micronaut-graphql-tools-processor:${VERSION}") }
            tasks.register("reportCompilerArgs") {
                val compile = tasks.named<JavaCompile>("compileJava")
                doLast { compile.get().options.compilerArgumentProviders.forEach { println("ARGS=" + it.asArguments().toList()) } }
            }
        """)
        schema(SCHEMA, 'child/src/custom/schema/schema.graphqls')
        write('build.gradle.kts', """
            import io.micronaut.graphql.tools.gradle.GraphQLToolsExtension
            import io.micronaut.graphql.tools.gradle.options.RootContracts

            plugins { id("io.micronaut.graphql.tools") apply false }
            evaluationDependsOn(":child")
            val child = project(":child")
            check(child.state.executed)
            child.pluginManager.apply("io.micronaut.graphql.tools")
            child.repositories { maven { url = uri("${processorRepository}") }; maven { url = uri("${repository()}") }; mavenCentral() }
            child.extensions.configure<GraphQLToolsExtension> {
                addRuntimeDependency.set(false)
                codegen {
                    packageName.set("example")
                    rootContracts.set(RootContracts.NONE)
                    schemaDirs.from(child.layout.projectDirectory.dir("src/custom/schema"))
                }
            }
        """.stripIndent())

        when:
        def result = build(gradle, ':child:generateGraphQL', ':child:reportCompilerArgs')

        then:
        result.task(':child:generateGraphQL').outcome in [TaskOutcome.SUCCESS, TaskOutcome.FROM_CACHE]
        exists('child/build/generated/sources/graphqlTools/main/example/model/Book.java')
        result.output.contains("-Amicronaut.graphql.tools.processor.schema.dirs=${project.resolve('child').toRealPath()}/src/custom/schema")

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "source root is attached after ordinary evaluation callbacks on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('''
            codegen {
                packageName = "example"
                outputDirectory = layout.buildDirectory.dir("custom/generated")
            }
        ''') + '''
            java { withSourcesJar() }
            afterEvaluate {
                val output = graphqlTools.codegenSpecs.getByName("main").outputDirectory.get().asFile
                check(output == layout.buildDirectory.dir("custom/generated").get().asFile)
                check(output !in sourceSets.main.get().java.srcDirs)
            }
        ''')

        when:
        def first = build(gradle, 'sourcesJar', CONFIGURATION_CACHE)
        def second = build(gradle, 'sourcesJar', CONFIGURATION_CACHE)

        then:
        first.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        first.task(':sourcesJar').outcome == TaskOutcome.SUCCESS
        !cacheProblems(first)
        !cacheProblems(second)
        second.output.contains('Configuration cache entry reused')
        exists('build/custom/generated/example/model/Book.java')
        new ZipFile(project.resolve('build/libs/sample-sources.jar').toFile()).withCloseable { jar ->
            jar.getEntry('example/model/Book.java') != null
        }

        where:
        gradle << GRADLE_VERSIONS
    }

    /**
     * A repository that holds an empty artifact of the processor at the version of the plugin: the processor must resolve for the
     * unresolved-artifact check, and nothing runs it. The functional repository holds no processor.
     */
    private String stubProcessorRepository() {
        def directory = workspaceRepository.resolve('io/micronaut/graphql/tools/micronaut-graphql-tools-processor/' + VERSION)
        Files.createDirectories(directory)
        Files.writeString(directory.resolve('micronaut-graphql-tools-processor-' + VERSION + '.pom'), """<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>io.micronaut.graphql.tools</groupId>
  <artifactId>micronaut-graphql-tools-processor</artifactId>
  <version>${VERSION}</version>
</project>
""")
        new JarOutputStream(Files.newOutputStream(directory.resolve('micronaut-graphql-tools-processor-' + VERSION + '.jar'))).withCloseable {
            it.putNextEntry(new ZipEntry('stub.txt'))
            it.write('stub'.bytes)
            it.closeEntry()
        }
        workspaceRepository.toUri().toString()
    }
}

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

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assumptions
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarOutputStream
import java.util.stream.Collectors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * The shared setup of the TestKit scenarios: a sample project that resolves the generator from the build repository, a runner for a
 * given Gradle version, and the rule that Gradle 8.14 needs a JDK that it supports.
 */
abstract class PluginFunctionalSpec extends Specification {

    static final String LOWEST = System.getProperty('plugin.lowest-gradle')
    static final String CURRENT = System.getProperty('plugin.current-gradle')
    static final String VERSION = System.getProperty('plugin.version')
    static final List<String> GRADLE_VERSIONS = [LOWEST, CURRENT].unique()
    protected static final String PLATFORM = System.getProperty('plugin.micronaut-platform')
    protected static final String CONFIGURATION_CACHE = '--configuration-cache'
    protected static final List<String> CACHE_PROBLEMS = ['problem was found', 'problems were found', 'Configuration cache problems']

    static final String SCHEMA = '''type Query {
  book(id: ID!): Book
}

type Book {
  id: ID!
  title: String!
}
'''

    @TempDir
    Path project

    @TempDir
    Path buildCache

    protected void settings() {
        write('settings.gradle.kts', pluginRepositories() + """
            rootProject.name = "sample"
            buildCache { local { directory = file("${buildCache.toString().replace('\\', '/')}") } }
        """.stripIndent())
        write('gradle.properties', "org.gradle.caching=true\norg.gradle.vfs.watch=false\n" + downloadRetry() + javaHome())
    }

    protected void schema(String text = SCHEMA, String file = 'src/main/resources/graphql/schema.graphqls') {
        write(file, text)
    }

    protected String kotlinBuild(String extension = 'codegen { packageName = "example" }', String plugins = 'java') {
        """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                $plugins
                id("io.micronaut.graphql.tools")
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                addRuntimeDependency = false
                codegenSpecs.configureEach { rootContracts.convention(RootContracts.NONE) }
                $extension
            }
        """.stripIndent()
    }

    protected void write(String path, String text) {
        def file = project.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    protected BuildResult build(String gradle, String... arguments) {
        runner(gradle, arguments).build()
    }

    protected BuildResult buildAndFail(String gradle, String... arguments) {
        runner(gradle, arguments).buildAndFail()
    }

    protected GradleRunner runner(String gradle, String... arguments) {
        if (gradle == LOWEST) {
            Assumptions.assumeTrue(!javaHome().isEmpty() || Runtime.version().feature() <= 24,
                    "Gradle ${LOWEST} needs a JDK 24 or older and none is available")
        }
        GradleRunner.create()
                .withGradleVersion(gradle)
                .withProjectDir(project.toFile())
                .withTestKitDir(new File(System.getProperty('plugin.gradle-user-home')))
                .withPluginClasspath()
                .withArguments(['--stacktrace', '--warning-mode=none'] + arguments.toList())
    }

    /**
     * The `pluginManagement` block of a scenario's settings: Maven Central before the plugin portal, because Gradle does not go on to the
     * next repository when the first one fails (HTTP 429/5xx, a refused connection, #1657). NestedBuildProperties in buildSrc owns the text.
     */
    protected static String pluginRepositories() {
        String lines = System.getProperty('plugin.plugin-repositories')
        if (lines == null) {
            throw new IllegalStateException('plugin.plugin-repositories is not set: run the specs through the functionalTest task, which passes it')
        }
        lines.split(';').collect { it + '\n' }.join('')
    }

    /**
     * The gradle.properties lines that make a scenario wait out a Maven Central HTTP 429 as the root build does: a TestKit project does not
     * read the root gradle.properties, and Gradle's default is three attempts, 3 seconds in all (#1637). Every scenario that writes a
     * gradle.properties adds them.
     */
    protected static String downloadRetry() {
        System.getProperty('plugin.download-retry').split(';').collect { it + '\n' }.join('')
    }

    protected boolean exists(String path) {
        Files.exists(project.resolve(path))
    }

    protected static String repository() {
        new File(System.getProperty('plugin.repository')).toURI().toString()
    }

    protected static String platform(String configuration) {
        "$configuration(platform(\"io.micronaut.platform:micronaut-platform:$PLATFORM\"))"
    }

    protected static TaskOutcome outcome(BuildResult result, String path) {
        result.task(path)?.outcome
    }

    protected static boolean cacheProblems(BuildResult result) {
        CACHE_PROBLEMS.any { result.output.contains(it) }
    }

    protected static boolean ranBefore(BuildResult result, String first, String second) {
        def paths = result.tasks*.path
        paths.contains(first) && paths.contains(second) && paths.indexOf(first) < paths.indexOf(second)
    }

    /** The entries of the sources jar that the project built into build/libs. */
    protected List<String> sourcesJarEntries() {
        def jar = Files.list(project.resolve('build/libs')).withCloseable { it.collect(Collectors.toList()) }
                .find { it.fileName.toString().endsWith('-sources.jar') }
        new ZipFile(jar.toFile()).withCloseable { zip -> zip.entries().collect { it.name } }
    }

    /**
     * Writes into {@code repository} an empty artifact of the processor at the version of the plugin, so that the processor resolves
     * (the unresolved-artifact check, and the wiring that reacts to the name) while nothing runs it: the functional repository holds
     * no processor.
     *
     * @return the URI of the repository
     */
    protected static String stubProcessorRepository(Path repository) {
        def directory = repository.resolve('io/micronaut/graphql/tools/micronaut-graphql-tools-processor/' + VERSION)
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
        repository.toUri().toString()
    }

    private static String javaHome() {
        def home = System.getProperty('plugin.compat-java-home')
        Runtime.version().feature() <= 24 || !home ? '' : "org.gradle.java.home=${home.replace('\\', '/')}\n"
    }
}

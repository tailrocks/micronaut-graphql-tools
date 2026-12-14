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

import java.nio.file.Files
import java.util.stream.Collectors

/**
 * The sample projects of the generated-source scenarios: a Java, a Kotlin (KSP or kapt) and a Groovy project that compile their own
 * sources against the records, sealed interfaces and enum that the generator writes for {@link #MODEL_SCHEMA}, with Micronaut's processors
 * introspecting them.
 */
abstract class LanguageProjectsFunctionalSpec extends PluginFunctionalSpec {

    protected static final String PLATFORM = System.getProperty('plugin.micronaut-platform')
    protected static final String MODEL_SCHEMA = '''type Query {
  book(id: ID!): Book
  search(text: String!): [SearchResult!]!
}

interface Node {
  id: ID!
}

type Book implements Node {
  id: ID!
  title: String!
  genre: Genre
}

type Author implements Node {
  id: ID!
  name: String!
}

union SearchResult = Book | Author

enum Genre {
  FANTASY
}
'''
    protected static final List<String> INTROSPECTIONS = ['$Book$Introspection.class', '$Author$Introspection.class', '$Node$Introspection.class']
    protected static final String SOURCES_JAR = 'java { withSourcesJar() }\n'

    protected String platform(String configuration) {
        "$configuration(platform(\"io.micronaut.platform:micronaut-platform:$PLATFORM\"))"
    }

    protected void javaProject() {
        settings()
        schema(MODEL_SCHEMA)
        write('build.gradle.kts', kotlinBuild() + SOURCES_JAR + """
            dependencies {
                ${platform('implementation')}
                ${platform('annotationProcessor')}
                implementation("io.micronaut:micronaut-inject")
                annotationProcessor("io.micronaut:micronaut-inject-java")
            }
        """.stripIndent())
        write('src/main/java/example/App.java', '''package example;

import example.model.Author;
import example.model.Book;
import example.model.Genre;
import example.model.Node;
import example.model.SearchResult;

public class App {
    public static SearchResult first() {
        return new Book("1", "Title", Genre.FANTASY);
    }

    public static Node author() {
        return new Author("2", "Name");
    }

    public static String describe(SearchResult result) {
        if (result instanceof Book book) {
            return book.title();
        }
        return ((Author) result).name();
    }
}
''')
    }

    protected void kotlinProject(String processorPlugin, String processorDependencies) {
        settings()
        schema(MODEL_SCHEMA)
        write('build.gradle.kts', """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                id("org.jetbrains.kotlin.jvm") version "${System.getProperty('plugin.kotlin')}"
                $processorPlugin
                id("io.micronaut.graphql.tools")
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                addRuntimeDependency = false
                codegenSpecs.configureEach { rootContracts.convention(RootContracts.NONE) }
                codegen { packageName = "example" }
            }
            java {
                sourceCompatibility = JavaVersion.VERSION_21
                targetCompatibility = JavaVersion.VERSION_21
            }
            kotlin {
                compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) }
            }
            dependencies {
                ${platform('implementation')}
                implementation("io.micronaut:micronaut-inject")
                $processorDependencies
            }
        """.stripIndent() + SOURCES_JAR)
        write('src/main/kotlin/example/App.kt', '''package example

import example.model.Author
import example.model.Book
import example.model.Genre
import example.model.Node
import example.model.SearchResult

object App {
    fun first(): SearchResult = Book("1", "Title", Genre.FANTASY)

    fun author(): Node = Author("2", "Name")

    fun describe(result: SearchResult): String = when (result) {
        is Book -> result.title
        is Author -> result.name
    }
}
''')
    }

    protected void groovyProject() {
        settings()
        schema(MODEL_SCHEMA)
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example" }', 'groovy') + SOURCES_JAR + """
            dependencies {
                ${platform('implementation')}
                ${platform('annotationProcessor')}
                ${platform('compileOnly')}
                implementation("io.micronaut:micronaut-inject")
                implementation("org.apache.groovy:groovy:${System.getProperty('plugin.groovy')}")
                annotationProcessor("io.micronaut:micronaut-inject-java")
                compileOnly("io.micronaut:micronaut-inject-groovy")
            }
        """.stripIndent())
        write('src/main/groovy/example/App.groovy', '''package example

import example.model.Author
import example.model.Book
import example.model.Genre
import example.model.Node
import example.model.SearchResult

class App {
    static SearchResult first() { new Book('1', 'Title', Genre.FANTASY) }

    static Node author() { new Author('2', 'Name') }

    static String describe(SearchResult result) { result instanceof Book ? result.title() : ((Author) result).name() }
}
''')
    }

    protected void generatedGroovyProject() {
        settings()
        schema(MODEL_SCHEMA)
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; language = Language.GROOVY }', 'groovy') + SOURCES_JAR + """
            dependencies {
                ${platform('implementation')}
                ${platform('compileOnly')}
                implementation("io.micronaut:micronaut-inject")
                implementation("org.apache.groovy:groovy:${System.getProperty('plugin.groovy')}")
                compileOnly("io.micronaut:micronaut-inject-groovy")
            }
        """.stripIndent())
        write('src/main/groovy/example/App.groovy', '''package example

import example.model.Author
import example.model.Book
import example.model.Genre
import example.model.Node
import example.model.SearchResult

class App {
    static SearchResult first() { new Book('1', 'Title', Genre.FANTASY) }

    static Node author() { new Author('2', 'Name') }

    static String describe(SearchResult result) { result instanceof Book ? result.title : ((Author) result).name }
}
''')
    }

    protected boolean introspected() {
        def names = Files.walk(project.resolve('build')).withCloseable { paths ->
            paths.map { it.fileName.toString() }.collect(Collectors.toSet())
        }
        names.containsAll(INTROSPECTIONS)
    }

    protected static boolean ranBefore(BuildResult result, String first, String second) {
        def paths = result.tasks*.path
        paths.contains(first) && paths.contains(second) && paths.indexOf(first) < paths.indexOf(second)
    }
}

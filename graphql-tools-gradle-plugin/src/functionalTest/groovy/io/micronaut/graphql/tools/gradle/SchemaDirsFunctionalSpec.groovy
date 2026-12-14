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
 * A schema directory that is set replaces the default one, whichever of from, setFrom and assignment sets it: on a spec, on the
 * extension, and for the compile-time wiring.
 */
class SchemaDirsFunctionalSpec extends PluginFunctionalSpec {

    private static final String CATALOG = '''type Query {
  item(id: ID!): Item
}

type Item {
  id: ID!
  name: String!
}
'''

    private static final String OPERATION = 'query GetItem($id: ID!) { item(id: $id) { id name } }\n'

    private void projectFiles() {
        settings()
        schema()
        write('src/main/graphql/shared/catalog.graphqls', CATALOG)
        write('src/main/graphql/shared/GetItem.graphql', OPERATION)
    }

    private String kotlinClient(String set) {
        kotlinBuild("""
            codegen("catalog") {
                mode = Mode.CLIENT
                packageName = "example.catalog"
                $set
            }
            codegen { enabled = false }
        """.stripIndent())
    }

    private String groovyBuild(String extension) {
        """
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
                addRuntimeDependency = false
                codegenSpecs.configureEach { rootContracts.convention(RootContracts.NONE) }
                $extension
            }
        """.stripIndent()
    }

    private String generatedText(String spec) {
        def text = new StringBuilder()
        project.resolve("build/generated/sources/graphqlTools/$spec").toFile().eachFileRecurse { if (it.isFile()) text << it.text }
        text.toString()
    }

    @Unroll
    def "a client spec in a Kotlin build that sets schemaDirs with #form reads only that directory on Gradle #gradle"() {
        given:
        projectFiles()
        write('build.gradle.kts', kotlinClient(set))

        when:
        def result = build(gradle, 'generateCatalogGraphQL', '--rerun-tasks')
        def text = generatedText('catalog')

        then:
        result.task(':generateCatalogGraphQL').outcome.name() == 'SUCCESS'
        text.contains('Item')
        !text.contains('Book')

        where:
        [gradle, form, set] << [GRADLE_VERSIONS, [
                ['from', 'schemaDirs.from("src/main/graphql/shared")'],
                ['setFrom', 'schemaDirs.setFrom("src/main/graphql/shared")'],
                ['assignment', 'schemaDirs = files("src/main/graphql/shared")']]].combinations().collect { [it[0], it[1][0], it[1][1]] }
    }

    @Unroll
    def "a client spec in a Groovy build that sets schemaDirs with #form reads only that directory on Gradle #gradle"() {
        given:
        projectFiles()
        write('build.gradle', groovyBuild("""
            codegen('catalog') {
                mode = Mode.CLIENT
                packageName = 'example.catalog'
                $set
            }
            codegen { enabled = false }
        """))

        when:
        def result = build(gradle, 'generateCatalogGraphQL', '--rerun-tasks')
        def text = generatedText('catalog')

        then:
        result.task(':generateCatalogGraphQL').outcome.name() == 'SUCCESS'
        text.contains('Item')
        !text.contains('Book')

        where:
        [gradle, form, set] << [GRADLE_VERSIONS, [
                ['from', "schemaDirs.from('src/main/graphql/shared')"],
                ['setFrom', "schemaDirs.setFrom('src/main/graphql/shared')"],
                ['assignment', "schemaDirs = files('src/main/graphql/shared')"]]].combinations().collect { [it[0], it[1][0], it[1][1]] }
    }

    @Unroll
    def "graphqlTools.schemaDirs.from replaces the default for a spec that sets nothing in a #dsl build on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('src/main/graphql/shared/catalog.graphqls', CATALOG)
        if (dsl == 'Kotlin') {
            write('build.gradle.kts', kotlinBuild('schemaDirs.from("src/main/graphql/shared")\n codegen { packageName = "example" }'))
        } else {
            write('build.gradle', groovyBuild("schemaDirs.from('src/main/graphql/shared')\n codegen { packageName = 'example' }"))
        }

        when:
        def result = build(gradle, 'generateGraphQL', '--rerun-tasks')
        def text = generatedText('main')

        then:
        result.task(':generateGraphQL').outcome.name() == 'SUCCESS'
        text.contains('Item')
        !text.contains('Book')

        where:
        [gradle, dsl] << [GRADLE_VERSIONS, ['Kotlin', 'Groovy']].combinations()
    }

    def "a spec schema directory overrides the extension for Java generation"() {
        given:
        settings()
        schema(SCHEMA, 'src/main/graphql/books/schema.graphqls')
        schema('''type Query {
  library: Library
}

type Library {
  name: String!
}
''', 'src/main/graphql/library/schema.graphqls')
        write('build.gradle.kts', kotlinBuild('''
            schemaDirs.from("src/main/graphql/books")
            codegen {
                schemaDirs.from("src/main/graphql/library")
                packageName = "example"
                language = Language.JAVA
            }
        '''))

        when:
        def result = build(CURRENT, 'generateGraphQL', '--rerun-tasks')
        def text = generatedText('main')

        then:
        result.task(':generateGraphQL').outcome.name() == 'SUCCESS'
        exists('build/generated/sources/graphqlTools/main/example/model/Library.java')
        !text.contains('Book')
    }

    def "the compile-time wiring gets the schema directories of the spec main, else graphqlTools.schemaDirs, else the default"() {
        given:
        settings()
        schema()
        write('src/main/graphql/shared/catalog.graphqls', CATALOG)
        write('src/main/graphql/other/catalog.graphqls', CATALOG)
        write('build.gradle.kts', kotlinBuild(extension) + """
            dependencies {
                annotationProcessor("io.micronaut.graphql.tools:micronaut-graphql-tools-processor:0")
            }
            tasks.register("report") {
                val compile = tasks.named<JavaCompile>("compileJava")
                doLast {
                    compile.get().options.compilerArgumentProviders.forEach { println("ARGS=" + it.asArguments().toList()) }
                }
            }
        """.stripIndent())

        when:
        def output = build(CURRENT, 'report').output
        def args = output.readLines().find { it.startsWith('ARGS=') }

        then:
        args.contains("schema.dirs=${project.toRealPath()}/${expected}, ")
        !args.contains(excluded)

        where:
        extension                                                                                       | expected                     | excluded
        'codegen { schemaDirs.from("src/main/graphql/shared") }'                                         | 'src/main/graphql/shared'    | 'src/main/resources/graphql'
        'schemaDirs.from("src/main/graphql/other")\n codegen { schemaDirs.from("src/main/graphql/shared") }' | 'src/main/graphql/shared'    | 'src/main/graphql/other'
        'schemaDirs.from("src/main/graphql/other")'                                                      | 'src/main/graphql/other'     | 'src/main/resources/graphql'
        'codegen { packageName = "example" }'                                                           | 'src/main/resources/graphql' | 'src/main/graphql'
    }
}

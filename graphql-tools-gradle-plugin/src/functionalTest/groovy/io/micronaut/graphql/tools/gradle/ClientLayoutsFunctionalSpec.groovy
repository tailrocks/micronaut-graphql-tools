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

/**
 * The two layouts of a build with several clients. Canonical sources: one schema and one set of operations in one place, which a
 * project for each client reads and generates its own package from. Separate generation units: one spec for each client in one
 * project, each with its own schema or operations, package, task and output directory.
 */
class ClientLayoutsFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String INVENTORY_SCHEMA = '''type Query {
  stock(warehouse: ID!): [Stock!]!
}

type Stock {
  item: String!
  count: Int!
  unit: Unit!
}

enum Unit {
  PIECE
  BOX
}
'''

    private void clientProject(String name, String packageName) {
        write("$name/build.gradle.kts", kotlinBuild("""
            codegen {
                mode = Mode.CLIENT
                packageName = "$packageName"
                schemaDirs.from(rootProject.file("canonical/schema"))
                client {
                    operations {
                        dirs.from(rootProject.file("canonical/operations"))
                    }
                }
            }
        """.stripIndent()))
    }

    private void canonicalProjects() {
        settings()
        write('settings.gradle.kts', project.resolve('settings.gradle.kts').text + 'include(":client-a", ":client-b")\n')
        files('canonical/schema', SCHEMA_FILES)
        files('canonical/operations', OPERATIONS + SHARED_OPERATIONS)
        clientProject('client-a', 'example.a')
        clientProject('client-b', 'example.b')
    }

    private static Map<String, String> asPackage(Map<String, String> snapshot, String from, String to) {
        snapshot.collectEntries { path, text ->
            [(path.replace(from.replace('.', '/'), to.replace('.', '/'))): text.replace(from, to)]
        }
    }

    def "canonical sources: two projects generate their own package from one schema and one set of operations on Gradle #gradle"() {
        given:
        canonicalProjects()

        when:
        def first = build(gradle, 'generateGraphQL')
        def a = snapshot('client-a/' + sourcesOf('main'))
        def b = snapshot('client-b/' + sourcesOf('main'))

        then:
        outcome(first, ':client-a:generateGraphQL') == TaskOutcome.SUCCESS
        outcome(first, ':client-b:generateGraphQL') == TaskOutcome.SUCCESS
        !a.isEmpty()
        a.keySet().every { it.startsWith('example/a/') }
        b.keySet().every { it.startsWith('example/b/') }
        asPackage(a, 'example.a', 'example.b') == b
        a.keySet().contains('example/a/model/AuthorWithBooks.java')

        when: 'one document of the canonical set changes'
        write('canonical/operations/ListBooks.graphql', 'query ListBooks($limit: Int) { books(limit: $limit) { id } }\n')
        def edited = build(gradle, 'generateGraphQL')

        then:
        outcome(edited, ':client-a:generateGraphQL') == TaskOutcome.SUCCESS
        outcome(edited, ':client-b:generateGraphQL') == TaskOutcome.SUCCESS
        asPackage(snapshot('client-a/' + sourcesOf('main')), 'example.a', 'example.b') == snapshot('client-b/' + sourcesOf('main'))
        snapshot('client-a/' + sourcesOf('main')) != a

        when: 'a clean build restores both from the cache'
        build(gradle, 'clean')
        def restored = build(gradle, 'generateGraphQL')

        then:
        outcome(restored, ':client-a:generateGraphQL') == TaskOutcome.FROM_CACHE
        outcome(restored, ':client-b:generateGraphQL') == TaskOutcome.FROM_CACHE

        where:
        gradle << GRADLE_VERSIONS
    }

    private void separateUnits(String inventoryOptions = 'publishTypeMappings = false', String reportsOptions = 'publishTypeMappings = false') {
        settings()
        files('src/main/graphql/shared-schema', SCHEMA_FILES)
        files('src/main/graphql/client/catalog', OPERATIONS)
        files('src/main/graphql/client/inventory', ['schema.graphqls': INVENTORY_SCHEMA,
                                                    'stock.graphql'  : 'query Stock($warehouse: ID!) { stock(warehouse: $warehouse) { item count unit } }\n'])
        files('src/main/graphql/client/reports', ['AuthorReport.graphql': 'query AuthorReport { authors { name books { title genre } } }\n'])
        write('build.gradle.kts', kotlinBuild("""
            codegen("catalog") {
                mode = Mode.CLIENT
                packageName = "example.catalog"
                schemaDirs.from("src/main/graphql/shared-schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/client/catalog")
                    }
                }
            }
            codegen("inventory") {
                mode = Mode.CLIENT
                packageName = "example.inventory"
                schemaDirs.from("src/main/graphql/client/inventory")
                $inventoryOptions
            }
            codegen("reports") {
                mode = Mode.CLIENT
                packageName = "example.reports"
                schemaDirs.from("src/main/graphql/shared-schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/client/reports")
                    }
                }
                $reportsOptions
            }
        """.stripIndent()))
    }

    private static final List<String> UNIT_TASKS = [':generateCatalogGraphQL', ':generateInventoryGraphQL', ':generateReportsGraphQL']

    def "separate generation units: one package, one task and one output directory for each client on Gradle #gradle"() {
        given:
        separateUnits('', 'publishTypeMappings = false')

        when:
        def result = build(gradle, 'generateCatalogGraphQL', 'generateInventoryGraphQL', 'generateReportsGraphQL')
        def catalog = snapshot(sourcesOf('catalog'))
        def inventory = snapshot(sourcesOf('inventory'))
        def reports = snapshot(sourcesOf('reports'))

        then:
        UNIT_TASKS.every { outcome(result, it) == TaskOutcome.SUCCESS }
        !build(gradle, 'tasks', '--all').output.contains('generateGraphQL')
        !exists(sourcesOf('main'))
        catalog.keySet().contains('example/catalog/model/GetBook.java')
        catalog.keySet().every { it.startsWith('example/catalog/') }
        inventory.keySet().contains('example/inventory/model/Stock.java')
        inventory.keySet().every { it.startsWith('example/inventory/') }
        reports.keySet().contains('example/reports/model/AuthorReport.java')
        reports.keySet().every { it.startsWith('example/reports/') }
        !reports.keySet().any { it.contains('GetBook') }

        when: 'one operation of the catalog changes'
        write('src/main/graphql/client/catalog/GetBook.graphql', 'query GetBook($id: ID!) { book(id: $id) { id } }\n')
        def edited = build(gradle, 'generateCatalogGraphQL', 'generateInventoryGraphQL', 'generateReportsGraphQL')

        then:
        outcome(edited, ':generateCatalogGraphQL') == TaskOutcome.SUCCESS
        outcome(edited, ':generateInventoryGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(edited, ':generateReportsGraphQL') == TaskOutcome.UP_TO_DATE
        snapshot(sourcesOf('inventory')) == inventory
        snapshot(sourcesOf('reports')) == reports

        when: 'the schema that the catalog and the reports share changes'
        write('src/main/graphql/shared-schema/author.graphqls', 'type Author {\n  id: ID!\n  name: String!\n  born: Int\n}\n')
        def schemaEdited = build(gradle, 'generateCatalogGraphQL', 'generateInventoryGraphQL', 'generateReportsGraphQL')

        then:
        outcome(schemaEdited, ':generateCatalogGraphQL') == TaskOutcome.SUCCESS
        outcome(schemaEdited, ':generateInventoryGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(schemaEdited, ':generateReportsGraphQL') == TaskOutcome.SUCCESS

        where:
        gradle << GRADLE_VERSIONS
    }

    def "several units publish one merged type mappings file of the module on Gradle #gradle"() {
        given:
        separateUnits('', 'publishTypeMappings = false')

        when:
        def result = build(gradle, 'processResources', CONFIGURATION_CACHE)

        then:
        outcome(result, ':processResources') == TaskOutcome.SUCCESS
        outcome(result, ':generateCatalogGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':generateInventoryGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':mergeGraphQLResources') == TaskOutcome.SUCCESS
        exists('build/resources/main/META-INF/micronaut-graphql-tools/type-mappings.properties')
        ['Genre=', 'Unit='].every {
            project.resolve('build/resources/main/META-INF/micronaut-graphql-tools/type-mappings.properties').text.contains(it)
        }
        !cacheProblems(result)

        when:
        def reused = build(gradle, 'processResources', CONFIGURATION_CACHE)

        then:
        reused.output.contains('Reusing configuration cache')
        !cacheProblems(reused)

        where:
        gradle << GRADLE_VERSIONS
    }
}

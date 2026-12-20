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

import io.micronaut.graphql.tools.gradle.options.Mode
import org.gradle.api.Project
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

/**
 * The client convention plugin on a project of the test fixtures: what it applies, the specs it creates, and the dependencies it adds.
 */
class ClientConventionPluginSpec extends Specification {

    private static final String VERSION = System.getProperty('plugin.version')

    private static Project clientProject() {
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('io.micronaut.graphql.tools.client')
        project
    }

    private static Set<String> declared(Project project, String configuration) {
        project.configurations.getByName(configuration).dependencies.collect {
            "${it.group}:${it.name}${it.version == null ? '' : ':' + it.version}".toString()
        } as Set
    }

    def "the plugin applies the library plugin and the base plugin and creates the spec main in client mode"() {
        when:
        def project = clientProject()
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        then:
        project.pluginManager.hasPlugin('java-library')
        project.pluginManager.hasPlugin('io.micronaut.graphql.tools')
        extension.codegenSpecs.names == ['main'] as SortedSet
        extension.codegenSpecs.getByName('main').mode.get() == Mode.CLIENT
        project.tasks.findByName('generateGraphQL') instanceof GenerateGraphQLTask
    }

    def "the model package follows the package name unless it is set"() {
        given:
        def project = clientProject()
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        expect:
        extension.codegenSpecs.getByName('main').modelPackage.get() == ''

        when:
        extension.codegen { it.packageName.set('example.catalog') }

        then:
        extension.codegenSpecs.getByName('main').modelPackage.get() == 'example.catalog'

        when:
        extension.codegen { it.modelPackage.set('example.catalog.model') }

        then:
        extension.codegenSpecs.getByName('main').modelPackage.get() == 'example.catalog.model'
        extension.codegenSpecs.getByName('main').toOptionMap().modelPackage == 'example.catalog.model'
    }

    def "every spec is a client, and an explicit mode wins"() {
        given:
        def project = clientProject()
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        when:
        extension.codegen('second') { it.packageName.set('example.second') }
        extension.codegen('server') { it.mode.set(Mode.SERVER) }

        then:
        extension.codegenSpecs.getByName('second').mode.get() == Mode.CLIENT
        extension.codegenSpecs.getByName('server').mode.get() == Mode.SERVER
    }

    def "the client library is an api dependency, the BOM of the plugin's version is imported, and no server runtime is added"() {
        when:
        def project = clientProject()
        def bom = "io.micronaut.graphql.tools:micronaut-graphql-tools-bom:$VERSION".toString()

        then:
        declared(project, 'api').contains('io.micronaut.graphql.tools:micronaut-graphql-tools-client')
        declared(project, 'api').contains(bom)
        declared(project, 'annotationProcessor').contains(bom)
        !project.extensions.getByType(GraphQLToolsExtension).addRuntimeDependency.get()
        !declared(project, 'implementation').any { it.startsWith('io.micronaut.graphql.tools:micronaut-graphql-tools:') || it.contains('micronaut-graphql-tools-client') }
        !declared(project, 'api').any { it.contains(':micronaut-graphql-tools:') }
    }

    def "an explicit addRuntimeDependency adds the plugin's implementation dependency again"() {
        given:
        def project = clientProject()
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        when:
        extension.addRuntimeDependency.set(true)

        then:
        declared(project, 'implementation').contains("io.micronaut.graphql.tools:micronaut-graphql-tools-client:$VERSION".toString())
    }
}

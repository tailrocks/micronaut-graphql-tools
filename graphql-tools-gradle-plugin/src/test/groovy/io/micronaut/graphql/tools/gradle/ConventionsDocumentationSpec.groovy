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

import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Paths

/**
 * The default column of the option reference in the guide states the convention of each property of the spec.
 */
class ConventionsDocumentationSpec extends Specification {

    private static final Map<String, String> CLIENT = [
            clientStyle: 'style', clientPackageLayout: 'packageLayout', operationPackages: 'operationPackages', typePackage: 'typePackage',
            fragmentPackage: 'fragmentPackage', clientInterface: 'interfaceName', clientId: 'id', clientSchema: 'schema',
            generateInterface: 'generateInterface', generateClientClass: 'generateClass', clientClass: 'className', duplicateOperations: 'duplicateOperations',
            deprecatedRequiredInputs: 'deprecatedRequiredInputs', unmappedScalars: 'unmappedScalars', scalarCompatibility: 'scalarCompatibility'].asImmutable()

    def "the default column of the option reference states the convention of every option"() {
        given:
        def rows = Files.readAllLines(Paths.get(System.getProperty('plugin.options-page'))).findAll { it.startsWith('| `') }
                .collect { line -> line.substring(2).split(' \\| ', 3).collect { it.trim() } }
        def spec = ProjectBuilder.builder().build().objects.newInstance(CodegenSpec, 'main')
        def defaultOf = { String name ->
            rows.find { row -> row[0].split(', ').collect { it.replace('`', '') }.contains(name) }?.getAt(2)
        }
        def byName = [:]
        CodegenSpec.methods.findAll { it.name.startsWith('get') && it.parameterCount == 0 }.each { m ->
            def value = m.invoke(spec)
            if (value instanceof Property || value instanceof ListProperty) {
                byName[m.name.substring(3).uncapitalize()] = value
            }
        }
        CLIENT.each { component, name -> byName[component] = spec.client."$name" }
        byName.operationIncludes = spec.client.operations.includes
        ['enabled', 'publishTypeMappings', 'packageName', 'outputDirectory', 'resourcesDirectory'].each { byName.remove(it) }

        when:
        def undocumented = byName.findAll { name, property ->
            def cell = defaultOf(name)
            def value = property.present ? property.get() : null
            def values = value instanceof Collection ? value : (value == null || value == '' ? [] : [value instanceof Enum ? value.name() : value.toString()])
            !(cell != null && (values.isEmpty() ? (cell =~ /^(empty|none|`[^`]*` and `[^`]*`; none|`<modelPackage>[^`]*` and )/).find() : values.every { cell.contains("`${it}`") }))
        }.collectEntries { name, property -> [(name): defaultOf(name) + ' vs ' + (property.present ? property.get() : null)] }

        then:
        undocumented == [:]
    }
}

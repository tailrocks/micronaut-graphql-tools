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
package example.library

import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator
import io.micronaut.graphql.tools.codegen.Options
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

// JVM only: it runs the generator, which is a build-time tool and not part of the application
class RegenerationSpec extends Specification {

    @TempDir
    Path directory

    private Map<String, String> generate(String schema) {
        Path dir = Files.createDirectories(directory.resolve(Integer.toString(schema.hashCode())))
        Files.writeString(dir.resolve('schema.graphqls'), schema)
        def parsed = Options.fromMap([
                'language'            : 'GROOVY',
                'packageName'         : 'example.generated',
                'interfaceTypes.size' : '1', 'interfaceTypes.0': '@open',
                'inputOmission'       : 'ARGUMENT_VALUE',
                'resolverFields.size' : '1', 'resolverFields.0': 'Book.summary',
                'identifierMappings.Query.class': 'classValue'])
        def result = GraphQLCodeGenerator.builder().withSchemaDirectory(dir).withOutputDirectory(directory.resolve('out'))
                .withOptions(parsed.options()).build().generate()
        assert !result.hasErrors(): result.diagnostics().toString()
        result.files().collectEntries { [(it.path()): it.content()] } as TreeMap
    }

    private static String schema() {
        RegenerationSpec.classLoader.getResourceAsStream('graphql/schema.graphqls').getText(StandardCharsets.UTF_8.name())
    }

    private static Set<String> changed(Map<String, String> before, Map<String, String> after) {
        (after.keySet().findAll { after[it] != before[it] } + before.keySet().findAll { !after.containsKey(it) }) as TreeSet
    }

    def 'generating the same schema twice writes identical files'() {
        expect:
        generate(schema()) == generate(schema())
    }

    def 'a new field of one type changes the files of that type only'() {
        when:
        def before = generate(schema())
        def after = generate(schema().replace('  name: String!\n  born: Instant\n', '  name: String!\n  born: Instant\n  email: String\n'))

        then:
        changed(before, after) == ['example/generated/model/Author.groovy', 'example/generated/names/AuthorNames.groovy'] as TreeSet
    }

    def 'a new query field adds its contract and touches the name constants of the root only'() {
        when:
        def before = generate(schema())
        def after = generate(schema().replace('  started: Instant!\n', '  started: Instant!\n  count: Int!\n'))

        then:
        changed(before, after) == ['example/generated/resolver/CountQueryResolver.groovy', 'example/generated/names/QueryNames.groovy'] as TreeSet
    }
}

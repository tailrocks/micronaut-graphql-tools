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
package example.comments

import graphql.GraphQL
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources
import spock.lang.Specification

// The runtime serves "#" comments as descriptions as graphql-java reads them, the default `raw` of
// micronaut.graphql.tools.schema.comment-descriptions (the TCK scenario comment-descriptions covers `trimmed`). The schema goes
// through the loader and the generator defaults that the runtime binder uses.
class CommentsAsDescriptionsSpec extends Specification {

    static final String SDL = '''
        type Query {
          # the hello
          hello(
            # arg
            n: Int
          ): String
          shelf: Shelf
        }
        # A shelf
        #
        # The shelf
        type Shelf {
          # dropped by the blank comment line
          #
          # the name
          name: String
          """sdl wins"""
          # ignored
          tag: String
          level: Level
        }
        enum Level {
          # low one
          LOW
          """high sdl"""
          # ignored
          HIGH
        }
    '''

    void "introspection serves the comments as descriptions with no configuration"() {
        given:
        def registry = SchemaSources.load([new SchemaSources.Source('schema.graphqls', SDL)]).registry()
        def schema = new SchemaGenerator().makeExecutableSchema(registry, RuntimeWiring.MOCKED_WIRING)

        when:
        def shelf = type(schema, 'Shelf', 'description fields { name description }')
        def query = type(schema, 'Query', 'fields { name description args { name description } }')
        def level = type(schema, 'Level', 'enumValues { name description }')

        then:
        shelf.description == ' The shelf'
        shelf.fields.collectEntries { [(it.name): it.description] } == [name: ' the name', tag: 'sdl wins', level: null]
        query.fields[0].description == ' the hello'
        query.fields[0].args[0].description == ' arg'
        level.enumValues.collectEntries { [(it.name): it.description] } == [LOW: ' low one', HIGH: 'high sdl']
    }

    private static Map type(schema, String name, String selection) {
        def result = GraphQL.newGraphQL(schema).build().execute("{ __type(name: \"$name\") { $selection } }")
        assert result.errors.empty: result.errors
        (result.getData() as Map).__type as Map
    }
}

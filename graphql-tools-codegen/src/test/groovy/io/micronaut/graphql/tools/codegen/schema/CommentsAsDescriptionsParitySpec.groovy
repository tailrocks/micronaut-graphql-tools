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
package io.micronaut.graphql.tools.codegen.schema

import io.micronaut.graphql.tools.codegen.Options
import spock.lang.Specification

// The runtime side of this case is SchemaCommentsAsDescriptionsSpec in graphql-tools-binding: the same SDL and the
// same expected texts, read from introspection. Keep the two in step.
class CommentsAsDescriptionsParitySpec extends Specification {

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

    def "with commentsAsDescriptions the generated docs carry the text the runtime serves"() {
        when:
        def ir = build(true).ir()
        def shelf = ir.models().find { it.names().sdlName() == 'Shelf' }
        def hello = ir.contracts()*.methods().flatten().find { it.name() == 'hello' }
        def level = ir.enums()[0]

        then:
        shelf.docs().description() == ' The shelf'
        shelf.fields().find { it.sdlName() == 'name' }.docs().description() == ' the name'
        shelf.fields().find { it.sdlName() == 'tag' }.docs().description() == 'sdl wins'
        hello.docs().description() == ' the hello'
        hello.arguments()[0].docs().description() == ' arg'
        level.values().find { it.sdlName() == 'LOW' }.docs().description() == ' low one'
        level.values().find { it.sdlName() == 'HIGH' }.docs().description() == 'high sdl'
    }

    def "without the option only the SDL descriptions are generated, which is the default"() {
        when:
        def ir = build(false).ir()
        def shelf = ir.models().find { it.names().sdlName() == 'Shelf' }

        then:
        shelf.docs().description() == null
        shelf.fields().find { it.sdlName() == 'tag' }.docs().description() == 'sdl wins'
        ir.enums()[0].values().find { it.sdlName() == 'LOW' }.docs().description() == null
    }

    private static IrResult build(boolean comments) {
        def options = Options.builder().packageName('com.example').commentsAsDescriptions(comments).build()
        def result = IrBuilder.fromSources([new SchemaSource('schema.graphqls', SDL)], options)
        assert result.diagnostics().empty: result.diagnostics()
        result
    }
}

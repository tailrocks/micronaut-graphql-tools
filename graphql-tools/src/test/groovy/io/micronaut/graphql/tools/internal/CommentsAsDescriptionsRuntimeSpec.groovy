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
package io.micronaut.graphql.tools.internal

import graphql.schema.GraphQLSchema
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.json.JsonMapper
import jakarta.inject.Singleton

// Pins the runtime path: the schema that SchemaBinder hands to the application context. The generator side of the
// same rule is CommentsAsDescriptionsParitySpec in graphql-tools-codegen.
class CommentsAsDescriptionsRuntimeSpec extends AbstractSpec {

    static final String SPEC_NAME = "CommentsAsDescriptionsRuntimeSpec"

    static final String SCHEMA = '''
type Query {
  # the hello
  hello: String
  book: Book
  #
  empty: Empty
}
# first line
# second line
type Book {
  # the title
  title: String
}
#
type Empty {
  a: String
}
'''

    def "the runtime schema serves one-line and multi-line comments as descriptions with no configuration"() {
        given:
        startContext(SCHEMA, SPEC_NAME)
        GraphQLSchema schema = applicationContext.getBean(GraphQLSchema)

        expect:
        schema.getObjectType('Query').getFieldDefinition('hello').description == ' the hello'
        schema.getObjectType('Book').description == ' first line\n second line'
        schema.getObjectType('Book').getFieldDefinition('title').description == ' the title'
    }

    def "a comment with only blank lines gives the same empty description at runtime and in the export"() {
        given:
        startContext(SCHEMA, SPEC_NAME)
        GraphQLSchema schema = applicationContext.getBean(GraphQLSchema)
        SchemaExportDocuments documents = SchemaExport.render(schema, jsonMapper())
        List<String> lines = documents.sdl().readLines()
        int emptyType = lines.indexOf('type Empty {')

        expect: 'the runtime serves no description for the type and for the field that points to it'
        schema.getObjectType('Empty').description == null
        schema.getObjectType('Query').getFieldDefinition('empty').description == null

        and: 'the export prints no description line before the type'
        emptyType > 0
        lines[0..<emptyType].reverse().find { it.trim() } == '}'
    }

    def "the export prints one-line descriptions as single-line strings and multi-line ones as triple-quoted blocks"() {
        given:
        startContext(SCHEMA, SPEC_NAME)
        GraphQLSchema schema = applicationContext.getBean(GraphQLSchema)
        String sdl = SchemaExport.render(schema, jsonMapper()).sdl()

        expect:
        sdl.contains('" the hello"')
        !sdl.contains('""" the hello')
        sdl.contains('"""\n first line\n second line\n"""')
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String hello() {
            return 'hello'
        }

        Book book() {
            return null
        }

        Empty empty() {
            return null
        }
    }

    @GraphQLType
    static class Book {
        String title
    }

    @GraphQLType
    static class Empty {
        String a
    }

    private JsonMapper jsonMapper() {
        JsonMapper mapper = Stub()
        mapper.writeValueAsString(_ as Object) >> { List<Object> arguments -> groovy.json.JsonOutput.toJson(arguments.get(0)) }
        mapper
    }
}

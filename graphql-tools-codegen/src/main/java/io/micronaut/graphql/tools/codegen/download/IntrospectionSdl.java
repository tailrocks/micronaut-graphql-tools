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
package io.micronaut.graphql.tools.codegen.download;

import graphql.introspection.IntrospectionResultToSchema;
import graphql.language.Document;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.SchemaPrinter;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.schema.idl.UnExecutableSchemaGenerator;

import java.util.Map;
import java.util.Set;

/**
 * Turns the {@code data} of an introspection result into SDL: graphql-java converts it to a document, builds a schema without
 * data fetchers from it, and prints that schema with every list sorted by name, so that the text depends on the schema and not on
 * the order in which a server lists it. The definitions of the directives that the specification defines are left out.
 */
final class IntrospectionSdl {

    /** The directives of the GraphQL specification, which every schema has and a reader declares itself. */
    private static final Set<String> SPECIFIED_DIRECTIVES = Set.of("skip", "include", "deprecated", "specifiedBy", "oneOf");

    private IntrospectionSdl() {
    }

    /**
     * Converts the {@code data} member of an introspection response.
     *
     * @param data the map that holds {@code __schema}
     * @return the SDL, with a single line feed at the end
     * @throws IllegalArgumentException when the result does not describe a valid schema
     */
    static String toSdl(Map<String, Object> data) {
        GraphQLSchema schema;
        try {
            Document document = new IntrospectionResultToSchema().createSchemaDefinition(data);
            TypeDefinitionRegistry registry = new SchemaParser().buildRegistry(document);
            schema = UnExecutableSchemaGenerator.makeUnExecutableSchema(registry);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
        SchemaPrinter.Options options = SchemaPrinter.Options.defaultOptions()
                .includeScalarTypes(true)
                .includeSchemaDefinition(true)
                .includeDirectiveDefinitions(true)
                .includeDirectiveDefinition(name -> !SPECIFIED_DIRECTIVES.contains(name));
        String sdl = new SchemaPrinter(options).print(schema).replace("\r\n", "\n");
        return sdl.stripTrailing() + "\n";
    }
}

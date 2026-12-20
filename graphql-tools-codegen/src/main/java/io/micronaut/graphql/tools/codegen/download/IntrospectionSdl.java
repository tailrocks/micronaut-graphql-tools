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
import graphql.language.Argument;
import graphql.language.Definition;
import graphql.language.DirectiveDefinition;
import graphql.language.Directive;
import graphql.language.Document;
import graphql.language.FieldDefinition;
import graphql.language.InputObjectTypeDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.StringValue;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.SchemaPrinter;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.schema.idl.UnExecutableSchemaGenerator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
            Document document = withInputValueDeprecations(new IntrospectionResultToSchema().createSchemaDefinition(data), data);
            TypeDefinitionRegistry registry = new SchemaParser().buildRegistry(document);
            schema = UnExecutableSchemaGenerator.makeUnExecutableSchema(registry);
        } catch (RuntimeException e) {
            // no cause: its message is the one above, and a stack trace prints a cause without the redaction of the message
            throw new IllegalArgumentException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        SchemaPrinter.Options options = SchemaPrinter.Options.defaultOptions()
                .includeScalarTypes(true)
                .includeSchemaDefinition(true)
                .includeDirectiveDefinitions(true)
                .includeDirectiveDefinition(name -> !SPECIFIED_DIRECTIVES.contains(name));
        String sdl = new SchemaPrinter(options).print(schema).replace("\r\n", "\n");
        return sdl.stripTrailing() + "\n";
    }

    /**
     * Adds {@code @deprecated} to the arguments, the input fields and the directive arguments that the introspection result marks as
     * deprecated: graphql-java reads {@code isDeprecated} of fields and enum values, and not of input values.
     */
    private static Document withInputValueDeprecations(Document document, Map<String, Object> data) {
        Map<String, String> deprecated = new HashMap<>();
        if (data.get("__schema") instanceof Map<?, ?> schema) {
            if (schema.get("types") instanceof List<?> types) {
                for (Object type : types) {
                    if (type instanceof Map<?, ?> t) {
                        collect(deprecated, "input:" + t.get("name") + ".", t.get("inputFields"));
                        if (t.get("fields") instanceof List<?> fields) {
                            for (Object field : fields) {
                                if (field instanceof Map<?, ?> f) {
                                    collect(deprecated, "arg:" + t.get("name") + "." + f.get("name") + ".", f.get("args"));
                                }
                            }
                        }
                    }
                }
            }
            if (schema.get("directives") instanceof List<?> directives) {
                for (Object directive : directives) {
                    if (directive instanceof Map<?, ?> d) {
                        collect(deprecated, "directive:" + d.get("name") + ".", d.get("args"));
                    }
                }
            }
        }
        if (deprecated.isEmpty()) {
            return document;
        }
        List<Definition> definitions = new ArrayList<>();
        for (Definition<?> definition : document.getDefinitions()) {
            if (definition instanceof ObjectTypeDefinition type) {
                definitions.add(type.transform(builder -> builder.fieldDefinitions(fields(type.getName(), type.getFieldDefinitions(), deprecated))));
            } else if (definition instanceof InterfaceTypeDefinition type) {
                definitions.add(type.transform(builder -> builder.definitions(fields(type.getName(), type.getFieldDefinitions(), deprecated))));
            } else if (definition instanceof InputObjectTypeDefinition type) {
                definitions.add(type.transform(builder -> builder.inputValueDefinitions(
                        values("input:" + type.getName() + ".", type.getInputValueDefinitions(), deprecated))));
            } else if (definition instanceof DirectiveDefinition directive) {
                definitions.add(directive.transform(builder -> builder.inputValueDefinitions(
                        values("directive:" + directive.getName() + ".", directive.getInputValueDefinitions(), deprecated))));
            } else {
                definitions.add(definition);
            }
        }
        return document.transform(builder -> builder.definitions(definitions));
    }

    private static void collect(Map<String, String> deprecated, String prefix, Object values) {
        if (values instanceof List<?> list) {
            for (Object value : list) {
                if (value instanceof Map<?, ?> v && Boolean.TRUE.equals(v.get("isDeprecated"))) {
                    deprecated.put(prefix + v.get("name"), v.get("deprecationReason") instanceof String reason ? reason : null);
                }
            }
        }
    }

    private static List<FieldDefinition> fields(String type, List<FieldDefinition> fields, Map<String, String> deprecated) {
        List<FieldDefinition> result = new ArrayList<>();
        for (FieldDefinition field : fields) {
            result.add(field.transform(builder -> builder.inputValueDefinitions(
                    values("arg:" + type + "." + field.getName() + ".", field.getInputValueDefinitions(), deprecated))));
        }
        return result;
    }

    private static List<InputValueDefinition> values(String prefix, List<InputValueDefinition> values, Map<String, String> deprecated) {
        List<InputValueDefinition> result = new ArrayList<>();
        for (InputValueDefinition value : values) {
            String key = prefix + value.getName();
            if (deprecated.containsKey(key) && value.getDirectives("deprecated").isEmpty()) {
                String reason = deprecated.get(key);
                Directive.Builder directive = Directive.newDirective().name("deprecated");
                if (reason != null) {
                    directive.argument(Argument.newArgument().name("reason").value(StringValue.of(reason)).build());
                }
                result.add(value.transform(builder -> builder.directive(directive.build())));
            } else {
                result.add(value);
            }
        }
        return result;
    }
}

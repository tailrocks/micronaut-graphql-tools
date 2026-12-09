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
package io.micronaut.graphql.tools.codegen.schema;

import graphql.language.AstPrinter;
import graphql.language.Definition;
import graphql.language.DirectiveDefinition;
import graphql.language.EnumTypeExtensionDefinition;
import graphql.language.InputObjectTypeExtensionDefinition;
import graphql.language.InterfaceTypeExtensionDefinition;
import graphql.language.ObjectTypeExtensionDefinition;
import graphql.language.SDLDefinition;
import graphql.language.ScalarTypeDefinition;
import graphql.language.ScalarTypeExtensionDefinition;
import graphql.language.SchemaDefinition;
import graphql.language.SchemaExtensionDefinition;
import graphql.language.TypeDefinition;
import graphql.language.UnionTypeExtensionDefinition;
import graphql.schema.idl.ScalarInfo;
import graphql.schema.idl.TypeDefinitionRegistry;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Computes the schema hash used in the binding-manifest header from the definitions kept by the loader. */
final class SchemaFingerprint {

    private static final Set<String> ALWAYS_PROVIDED_DIRECTIVES =
            Set.of("include", "skip", "deprecated", "specifiedBy", "oneOf");
    private static final Set<String> PROVIDED_DIRECTIVES;

    static {
        Set<String> provided = new java.util.HashSet<>(ALWAYS_PROVIDED_DIRECTIVES);
        provided.addAll(new TypeDefinitionRegistry().getDirectiveDefinitions().keySet());
        PROVIDED_DIRECTIVES = Set.copyOf(provided);
    }

    private SchemaFingerprint() {
    }

    static String sha256(MergedSchema schema) {
        List<Part> parts = new ArrayList<>();
        boolean hasSchemaDefinition = false;
        for (SDLDefinition<?> definition : schema.definitions) {
            if (definition instanceof SchemaDefinition schemaDefinition) {
                boolean extension = definition instanceof SchemaExtensionDefinition;
                hasSchemaDefinition |= !extension;
                parts.add(new Part("", extension ? 1 : 0, schemaDefinition));
            } else if (definition instanceof TypeDefinition<?> typeDefinition) {
                boolean extension = isExtension(definition);
                if (!extension && typeDefinition instanceof ScalarTypeDefinition
                        && ScalarInfo.isGraphqlSpecifiedScalar(typeDefinition.getName())) {
                    continue;
                }
                parts.add(new Part(typeDefinition.getName(), extension ? 1 : 0, typeDefinition));
            } else if (definition instanceof DirectiveDefinition directive
                    && !PROVIDED_DIRECTIVES.contains(directive.getName())) {
                parts.add(new Part(directive.getName(), 0, directive));
            }
        }
        if (!hasSchemaDefinition && schema.types.get("Query") != null
                && schema.types.get("Query").kind == MergedSchema.MergedType.Kind.OBJECT) {
            SchemaDefinition.Builder implicit = SchemaDefinition.newSchemaDefinition();
            for (String[] operation : new String[][]{{"query", "Query"}, {"mutation", "Mutation"},
                    {"subscription", "Subscription"}}) {
                MergedSchema.MergedType type = schema.types.get(operation[1]);
                if (type != null && type.kind == MergedSchema.MergedType.Kind.OBJECT) {
                    implicit.operationTypeDefinition(graphql.language.OperationTypeDefinition.newOperationTypeDefinition()
                            .name(operation[0]).typeName(graphql.language.TypeName.newTypeName(operation[1]).build()).build());
                }
            }
            parts.add(new Part("", 0, implicit.build()));
        }
        parts.sort(Comparator.comparing(Part::name).thenComparingInt(Part::rank).thenComparing(Part::text));
        String printed = parts.stream().map(Part::text).collect(Collectors.joining("\n"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(printed.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static boolean isExtension(Definition<?> definition) {
        return definition instanceof ObjectTypeExtensionDefinition || definition instanceof InterfaceTypeExtensionDefinition
                || definition instanceof UnionTypeExtensionDefinition || definition instanceof EnumTypeExtensionDefinition
                || definition instanceof ScalarTypeExtensionDefinition || definition instanceof InputObjectTypeExtensionDefinition;
    }

    private record Part(String name, int rank, String text) {

        Part(String name, int rank, Definition<?> definition) {
            this(name, rank, AstPrinter.printAst(definition));
        }

    }
}

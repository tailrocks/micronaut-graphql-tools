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
package io.micronaut.graphql.tools.internal.wiring;

import graphql.language.FieldDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.TypeDefinition;
import graphql.schema.DataFetcher;
import graphql.schema.FieldCoordinates;
import graphql.schema.GraphQLCodeRegistry;
import graphql.schema.GraphQLScalarType;
import graphql.schema.TypeResolver;
import graphql.schema.idl.EnumValuesProvider;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaDirectiveWiring;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.schema.idl.TypeRuntimeWiring;
import graphql.schema.idl.WiringFactory;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer;
import io.micronaut.graphql.tools.internal.exceptions.checks.InvalidClaimedFieldsException;
import io.micronaut.graphql.tools.internal.exceptions.wiring.RuntimeWiringOverrideException;
import io.micronaut.graphql.tools.internal.manifest.BindingManifestRecorder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Applies the runtime wiring customizers in their order. */
@Internal
public final class GraphQLRuntimeWiringCustomizers {

    private GraphQLRuntimeWiringCustomizers() {
    }

    static Map<String, String> claims(List<GraphQLRuntimeWiringCustomizer> customizers, TypeDefinitionRegistry registry) {
        Map<String, String> claims = new TreeMap<>();
        List<String> problems = new ArrayList<>();
        for (GraphQLRuntimeWiringCustomizer customizer : customizers) {
            for (FieldCoordinates claim : customizer.getClaimedFields()) {
                String coordinate = claim.getTypeName() + "." + claim.getFieldName();
                String problem = claimProblem(claim, registry);
                if (problem == null) {
                    claims.putIfAbsent(coordinate, BindingManifestRecorder.nameOf(customizer.getClass()));
                } else {
                    problems.add(coordinate + ": " + problem + " (" + customizer.getClass().getName() + ")");
                }
            }
        }
        if (!problems.isEmpty()) {
            Collections.sort(problems);
            throw new InvalidClaimedFieldsException(problems);
        }
        return claims;
    }

    @Nullable
    private static String claimProblem(FieldCoordinates claim, TypeDefinitionRegistry registry) {
        TypeDefinition<?> type = registry.getType(claim.getTypeName()).orElse(null);
        if (type == null) {
            return "the schema defines no type " + claim.getTypeName();
        }
        if (!(type instanceof ObjectTypeDefinition objectType)) {
            return claim.getTypeName() + " is not an object type"
                    + (type instanceof InterfaceTypeDefinition
                    ? ": claim the field of each object type that implements it" : "");
        }
        if (objectType.getFieldDefinitions().stream().noneMatch(it -> it.getName().equals(claim.getFieldName()))) {
            return claim.getTypeName() + " defines no field " + claim.getFieldName();
        }
        return null;
    }

    /**
     * Applies the customizers after the library's own wiring. Each customizer gets a builder of its own, which holds
     * the wiring factory, code registry, field visibility and comparator registry of the shared builder but no
     * data fetcher, scalar, type resolver or enum values provider. Whatever the customizer registers is compared with
     * the shared wiring here, so every replacement is collected whether the graphql-java line rejects a replacement
     * in its builder or not, and the shared builder only receives what is new, so it is never handed a duplicate of
     * the library's wiring. A customizer cannot read the library's data fetchers, scalars, type resolvers or enum values
     * providers through the builder it gets.
     */
    static void apply(RuntimeWiring.Builder builder,
                      List<GraphQLRuntimeWiringCustomizer> customizers,
                      TypeDefinitionRegistry registry,
                      Map<String, String> claimed) {
        int first = 0;
        if (!customizers.isEmpty() && customizers.get(0) instanceof SchemaDirectiveWirings library) {
            library.customize(builder);
            first = 1;
        }
        if (customizers.size() == first) {
            return;
        }
        Map<String, Set<String>> fieldsByType = objectTypeFields(registry);
        List<String> replacements = new ArrayList<>();
        for (GraphQLRuntimeWiringCustomizer customizer : customizers.subList(first, customizers.size())) {
            String by = " (" + customizer.getClass().getName() + ")";
            RuntimeWiring shared = builder.build();
            Snapshot before = Snapshot.of(shared, fieldsByType.keySet());
            RuntimeWiring.Builder own = RuntimeWiring.newRuntimeWiring()
                    .wiringFactory(shared.getWiringFactory())
                    .codeRegistry(shared.getCodeRegistry())
                    .fieldVisibility(shared.getFieldVisibility())
                    .comparatorRegistry(shared.getComparatorRegistry());
            customizer.customize(own);
            RuntimeWiring registered = own.build();
            Snapshot added = Snapshot.of(registered, fieldsByType.keySet());
            before.replacedBy(added, fieldsByType, claimed.keySet()).forEach(it -> replacements.add(it + by));
            before.addNewTo(builder, added, registered, shared);
            before.restoreClearedDefaultDataFetchers(builder, Snapshot.of(builder.build(), fieldsByType.keySet()));
        }
        if (!replacements.isEmpty()) {
            throw new RuntimeWiringOverrideException(replacements);
        }
    }

    private static Map<String, Set<String>> objectTypeFields(TypeDefinitionRegistry registry) {
        Map<String, Set<String>> fieldsByType = new TreeMap<>();
        List<ObjectTypeDefinition> objectTypes = new ArrayList<>();
        for (TypeDefinition<?> type : registry.types().values()) {
            if (type instanceof ObjectTypeDefinition objectType) {
                objectTypes.add(objectType);
            }
        }
        registry.objectTypeExtensions().values().forEach(objectTypes::addAll);
        for (ObjectTypeDefinition objectType : objectTypes) {
            Set<String> fields = fieldsByType.computeIfAbsent(objectType.getName(), it -> new TreeSet<>());
            for (FieldDefinition field : objectType.getFieldDefinitions()) {
                fields.add(field.getName());
            }
        }
        registry.types().values().forEach(type -> fieldsByType.putIfAbsent(type.getName(), new TreeSet<>()));
        return fieldsByType;
    }

    private record Snapshot(
            Map<String, Map<String, DataFetcher>> dataFetchers,
            Map<String, DataFetcher> defaultDataFetchers,
            @Nullable WiringFactory wiringFactory,
            Map<String, GraphQLScalarType> scalars,
            Map<String, TypeResolver> typeResolvers,
            Map<String, SchemaDirectiveWiring> directiveWirings,
            Map<String, EnumValuesProvider> enumValuesProviders,
            GraphQLCodeRegistry codeRegistry
    ) {

        static Snapshot of(RuntimeWiring runtimeWiring, Set<String> typeNames) {
            Map<String, Map<String, DataFetcher>> dataFetchers = new TreeMap<>();
            runtimeWiring.getDataFetchers().forEach((type, fields) -> dataFetchers.put(type, new TreeMap<>(fields)));
            Map<String, DataFetcher> defaultDataFetchers = new TreeMap<>();
            for (String typeName : typeNames) {
                DataFetcher dataFetcher = runtimeWiring.getDefaultDataFetcherForType(typeName);
                if (dataFetcher != null) {
                    defaultDataFetchers.put(typeName, dataFetcher);
                }
            }
            return new Snapshot(
                    dataFetchers,
                    defaultDataFetchers,
                    runtimeWiring.getWiringFactory(),
                    new TreeMap<>(runtimeWiring.getScalars()),
                    new TreeMap<>(runtimeWiring.getTypeResolvers()),
                    new TreeMap<>(runtimeWiring.getRegisteredDirectiveWiring()),
                    new TreeMap<>(runtimeWiring.getEnumValuesProviders()),
                    runtimeWiring.getCodeRegistry()
            );
        }

        boolean restoreClearedDefaultDataFetchers(RuntimeWiring.Builder builder, Snapshot after) {
            boolean restored = false;
            for (Map.Entry<String, DataFetcher> entry : defaultDataFetchers.entrySet()) {
                if (after.defaultDataFetchers.get(entry.getKey()) == null) {
                    builder.type(TypeRuntimeWiring.newTypeWiring(entry.getKey())
                            .defaultDataFetcher(entry.getValue()).build());
                    restored = true;
                }
            }
            return restored;
        }

        /**
         * Names what {@code added}, the wiring a customizer registered on a builder of its own, registers again with
         * another instance than this snapshot holds, in the order of the replacement message.
         */
        List<String> replacedBy(Snapshot added, Map<String, Set<String>> fieldsByType, Set<String> claimed) {
            List<String> replaced = new ArrayList<>();
            added.dataFetchers.forEach((type, fields) -> fields.forEach((field, dataFetcher) -> {
                if (replaces(dataFetchers.getOrDefault(type, Map.of()).get(field), dataFetcher)) {
                    replaced.add("data fetcher of " + type + "." + field);
                }
            }));
            added.defaultDataFetchers.forEach((type, dataFetcher) -> {
                if (replaces(defaultDataFetchers.get(type), dataFetcher)) {
                    replaced.add("default data fetcher of " + type);
                }
            });
            if (added.wiringFactory != wiringFactory) {
                replaced.add("wiring factory");
            }
            added.scalars.forEach((name, scalar) -> {
                if (replaces(scalars.get(name), scalar)) {
                    replaced.add("scalar " + name);
                }
            });
            added.typeResolvers.forEach((type, typeResolver) -> {
                if (replaces(typeResolvers.get(type), typeResolver)) {
                    replaced.add("type resolver of " + type);
                }
            });
            added.directiveWirings.forEach((name, wiring) -> {
                if (replaces(directiveWirings.get(name), wiring)) {
                    replaced.add("directive wiring @" + name);
                }
            });
            added.enumValuesProviders.forEach((type, provider) -> {
                if (replaces(enumValuesProviders.get(type), provider)) {
                    replaced.add("enum values provider of " + type);
                }
            });
            replaced.addAll(replacedThroughCodeRegistry(added, fieldsByType, claimed));
            return replaced;
        }

        private static boolean replaces(@Nullable Object held, Object registered) {
            return held != null && held != registered;
        }

        /**
         * Hands the builder what {@code added} registers and this snapshot does not hold, and what a customizer
         * changed in the settings the customizer's builder started with. A registration of something this snapshot
         * holds is not handed over: it is a replacement, which the caller reports.
         */
        void addNewTo(RuntimeWiring.Builder builder, Snapshot added, RuntimeWiring registered, RuntimeWiring current) {
            Map<String, TypeRuntimeWiring.Builder> types = new TreeMap<>();
            added.dataFetchers.forEach((type, fields) -> fields.forEach((field, dataFetcher) -> {
                if (!dataFetchers.getOrDefault(type, Map.of()).containsKey(field)) {
                    types.computeIfAbsent(type, TypeRuntimeWiring::newTypeWiring).dataFetcher(field, dataFetcher);
                }
            }));
            added.defaultDataFetchers.forEach((type, dataFetcher) -> {
                if (!defaultDataFetchers.containsKey(type)) {
                    types.computeIfAbsent(type, TypeRuntimeWiring::newTypeWiring).defaultDataFetcher(dataFetcher);
                }
            });
            added.typeResolvers.forEach((type, typeResolver) -> {
                if (!typeResolvers.containsKey(type)) {
                    types.computeIfAbsent(type, TypeRuntimeWiring::newTypeWiring).typeResolver(typeResolver);
                }
            });
            added.enumValuesProviders.forEach((type, provider) -> {
                if (!enumValuesProviders.containsKey(type)) {
                    types.computeIfAbsent(type, TypeRuntimeWiring::newTypeWiring).enumValues(provider);
                }
            });
            types.values().forEach(builder::type);
            added.scalars.forEach((name, scalar) -> {
                if (!scalars.containsKey(name)) {
                    builder.scalar(scalar);
                }
            });
            added.directiveWirings.forEach((name, wiring) -> {
                if (!directiveWirings.containsKey(name)) {
                    builder.directive(name, wiring);
                }
            });
            registered.getDirectiveWiring().forEach(builder::directiveWiring);
            if (registered.getFieldVisibility() != current.getFieldVisibility()) {
                builder.fieldVisibility(registered.getFieldVisibility());
            }
            if (registered.getComparatorRegistry() != current.getComparatorRegistry()) {
                builder.comparatorRegistry(registered.getComparatorRegistry());
            }
            if (added.codeRegistry != codeRegistry) {
                builder.codeRegistry(added.codeRegistry);
            }
        }

        private List<String> replacedThroughCodeRegistry(Snapshot after, Map<String, Set<String>> fieldsByType,
                                                         Set<String> claimed) {
            List<String> replaced = new ArrayList<>();
            if (after.codeRegistry == codeRegistry) {
                return replaced;
            }
            GraphQLCodeRegistry.Builder now = GraphQLCodeRegistry.newCodeRegistry(after.codeRegistry);
            GraphQLCodeRegistry.Builder then = GraphQLCodeRegistry.newCodeRegistry(codeRegistry);
            Set<String> wiredFields = new TreeSet<>();
            dataFetchers.forEach((type, fields) -> fields.keySet().forEach(field -> wiredFields.add(type + "." + field)));
            defaultDataFetchers.keySet().forEach(type -> fieldsByType.getOrDefault(type, Set.of())
                    .forEach(field -> wiredFields.add(type + "." + field)));
            wiredFields.removeAll(claimed);
            for (String coordinate : wiredFields) {
                int dot = coordinate.indexOf('.');
                FieldCoordinates coordinates = FieldCoordinates.coordinates(
                        coordinate.substring(0, dot), coordinate.substring(dot + 1));
                if (now.hasDataFetcher(coordinates) && !then.hasDataFetcher(coordinates)) {
                    replaced.add("data fetcher of " + coordinate + ", through the code registry");
                }
            }
            for (String type : typeResolvers.keySet()) {
                if (now.hasTypeResolver(type) && !then.hasTypeResolver(type)) {
                    replaced.add("type resolver of " + type + ", through the code registry");
                }
            }
            return replaced;
        }

    }

}

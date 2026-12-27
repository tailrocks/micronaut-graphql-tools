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
package io.micronaut.graphql.tools.binding.internal.model;

import io.micronaut.core.annotation.Internal;

/**
 * The binary names of the library annotations that the rules read. The compile-time adapter cannot load the annotation
 * classes, so every rule refers to them by these names.
 */
@Internal
public final class AnnotationNames {

    /** Micronaut's marker for a method whose {@code Publisher} return emits at most one value. */
    public static final String SINGLE_RESULT = "io.micronaut.core.async.annotation.SingleResult";
    public static final String ACCESSORS_STYLE = "io.micronaut.core.annotation.AccessorsStyle";
    public static final String INTROSPECTED = "io.micronaut.core.annotation.Introspected";

    /**
     * The marker of the hand-written guard rule: the processor puts it on a concrete Kotlin class that the code generator did not
     * write, so that the startup checks the guards of that class.
     */
    public static final String KOTLIN_CLASS = "io.micronaut.graphql.tools.internal.KotlinClass";

    /**
     * The marker that the processor puts on every Kotlin class it visits, so that the startup knows the class is Kotlin without
     * reading the Kotlin metadata annotation by reflection (Micronaut's own annotation metadata leaves that annotation out).
     */
    public static final String KOTLIN_SOURCE = "io.micronaut.graphql.tools.internal.KotlinSource";

    private static final String PACKAGE = "io.micronaut.graphql.tools.annotation.";
    private static final String RESOLVERS = "io.micronaut.graphql.tools.resolver.";

    /** {@code @GraphQLIgnore}. */
    public static final String IGNORE = PACKAGE + "GraphQLIgnore";
    /** {@code @GraphQLRootResolver}. */
    public static final String ROOT_RESOLVER = PACKAGE + "GraphQLRootResolver";
    /** {@code @GraphQLTypeResolver}. */
    public static final String TYPE_RESOLVER = PACKAGE + "GraphQLTypeResolver";
    /** {@code @GraphQLSchemaCoordinate}. */
    public static final String SCHEMA_COORDINATE = PACKAGE + "GraphQLSchemaCoordinate";
    /** {@code @GraphQLArgument}. */
    public static final String ARGUMENT = PACKAGE + "GraphQLArgument";
    /** {@code @GraphQLContextValue}. */
    public static final String CONTEXT_VALUE = PACKAGE + "GraphQLContextValue";
    /** {@code @GraphQLInput}. */
    public static final String INPUT = PACKAGE + "GraphQLInput";
    /** {@code @GraphQLType}. */
    public static final String TYPE = PACKAGE + "GraphQLType";
    /** {@code @GraphQLModels}. */
    public static final String MODELS = PACKAGE + "GraphQLModels";
    /** {@code @GraphQLField}. */
    public static final String FIELD = PACKAGE + "GraphQLField";

    /** {@code QueryResolver}, the marker interface of a root resolver of the query type. */
    public static final String QUERY_RESOLVER = RESOLVERS + "QueryResolver";
    /** {@code MutationResolver}, the marker interface of a root resolver of the mutation type. */
    public static final String MUTATION_RESOLVER = RESOLVERS + "MutationResolver";
    /** {@code SubscriptionResolver}, the marker interface of a root resolver of the subscription type. */
    public static final String SUBSCRIPTION_RESOLVER = RESOLVERS + "SubscriptionResolver";
    /** {@code TypeResolver}, the marker interface of a type resolver whose source type is its type argument. */
    public static final String TYPE_RESOLVER_MARKER = RESOLVERS + "TypeResolver";

    private AnnotationNames() {
    }
}

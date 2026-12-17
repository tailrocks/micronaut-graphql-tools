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
package io.micronaut.graphql.tools.internal.wiring.interfaces;

import graphql.language.TypeDefinition;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.binding.internal.rules.TypeClassDerivation;
import io.micronaut.graphql.tools.internal.exceptions.configuration.InvalidConfigurationException;
import io.micronaut.graphql.tools.internal.exceptions.implementation.AmbiguousTypeClassException;
import io.micronaut.graphql.tools.internal.model.GraphQLBeanIntrospectionRegistry;
import io.micronaut.graphql.tools.mapping.MappingContext;
import io.micronaut.graphql.tools.mapping.SchemaMappingDictionary;

import java.util.List;

/**
 * The class or interface that stands for a GraphQL object type required by a union or interface. Lookup first checks the
 * dictionary; if there is no entry, {@link TypeClassDerivation} matches {@code @GraphQLType(name)} or the naming
 * convention. An explicit dictionary entry wins, and multiple derived matches fail startup. If these lookups find
 * nothing and the declared Java type or one of its ancestors is sealed, a candidate that implements or extends the
 * declared type is matched by its {@code @GraphQLType(name)} value or simple name. Without a sealed ancestor, no
 * sealed-hierarchy fallback applies, but an introspected interface that is assignable to the declared type (it may be the
 * declared type itself) and declares the name with {@code @GraphQLType(name)} stands for the object type: the contract that
 * a hand-written class implements. Lookup runs once for each type at startup using compile-time introspection metadata;
 * requests use the cached type resolver.
 */
@Internal
final class TypeClasses {

    private final SchemaMappingDictionary dictionary;
    private final GraphQLBeanIntrospectionRegistry registry;
    @Nullable
    private final String convention;

    TypeClasses(SchemaMappingDictionary dictionary, GraphQLBeanIntrospectionRegistry registry, @Nullable String convention) {
        this.dictionary = dictionary;
        this.registry = registry;
        this.convention = convention;
        String problem = TypeClassDerivation.validate(convention);
        if (problem != null) {
            throw new InvalidConfigurationException(BindingCode.INVALID_TYPE_CLASS_CONVENTION,
                    "micronaut.graphql.tools.type-class-convention is not valid:", List.of(problem));
        }
    }

    /**
     * @param type           an object or interface type of a union or interface
     * @param mappingContext where the failure is reported
     * @return its class, or {@code null} when neither the dictionary nor the derivation names one
     * @throws AmbiguousTypeClassException if no dictionary entry exists and several classes match
     */
    @Nullable
    Class<?> find(TypeDefinition<?> type, MappingContext mappingContext) {
        Class<?> mapped = dictionary.getTypes().get(type.getName());
        if (mapped != null) {
            return mapped;
        }
        return findDerived(type, mappingContext, registry.getTypeClassCandidates());
    }

    /**
     * @param type           an object type of a union or interface
     * @param declaredClass  the Java type that the field declares for the union or interface
     * @param mappingContext where the failure is reported
     * @return the dictionary or derived type, else a name-matched introspected candidate assignable to
     * {@code declaredClass} when it or an ancestor is sealed, else an introspected interface assignable to
     * {@code declaredClass} that declares the name with {@code @GraphQLType(name)}, else {@code null}
     * @throws AmbiguousTypeClassException if no dictionary entry exists and several classes match
     */
    @Nullable
    Class<?> find(TypeDefinition<?> type, Class<?> declaredClass, MappingContext mappingContext) {
        Class<?> found = find(type, mappingContext);
        if (found != null) {
            return found;
        }
        return hasSealedAncestor(declaredClass) ? findPermitted(type, declaredClass, mappingContext)
                : findDeclaredContract(type, declaredClass, mappingContext);
    }

    /**
     * Uses a generated class when no runtime class mapping overrides it.
     *
     * @param type the schema type
     * @param generatedClass the class emitted for the type
     * @param mappingContext the binding location
     * @return the selected class
     */
    Class<?> findGenerated(TypeDefinition<?> type, Class<?> generatedClass, MappingContext mappingContext) {
        return findGenerated(type, null, generatedClass, mappingContext);
    }

    /**
     * Uses the normal type mapping before the generated class, including members of a sealed declared type.
     *
     * @param type the schema object type
     * @param declaredClass the Java type declared for its union or interface, or {@code null}
     * @param generatedClass the class emitted for the type
     * @param mappingContext the binding location
     * @return the dictionary entry, derived or permitted class, or the generated class
     */
    Class<?> findGenerated(TypeDefinition<?> type, @Nullable Class<?> declaredClass, Class<?> generatedClass,
                           MappingContext mappingContext) {
        Class<?> mapped = dictionary.getTypes().get(type.getName());
        if (mapped != null) {
            return mapped;
        }

        List<TypeClassDerivation.Candidate> candidates = convention == null || convention.isBlank()
                ? registry.getNamedTypeClassCandidates()
                : registry.getTypeClassCandidates();
        Class<?> derived = findDerived(type, mappingContext, candidates);
        if (derived != null) {
            return derived;
        }
        if (declaredClass != null) {
            Class<?> permitted = hasSealedAncestor(declaredClass) ? findPermitted(type, declaredClass, mappingContext)
                    : findDeclaredContract(type, declaredClass, mappingContext);
            if (permitted != null) {
                return permitted;
            }
        }
        return generatedClass;
    }

    @Nullable
    private Class<?> findDerived(TypeDefinition<?> type, MappingContext mappingContext,
                                 List<TypeClassDerivation.Candidate> candidates) {
        List<String> matches = TypeClassDerivation.matching(type.getName(), convention, candidates);
        if (matches.size() > 1) {
            throw new AmbiguousTypeClassException(mappingContext, type.getName(), matches);
        }
        return matches.isEmpty() ? null : registry.getCandidateClass(matches.get(0));
    }

    // An open type that extends a sealed type is a member of the sealed hierarchy: its implementations are the introspected
    // classes it is assignable from, as for the sealed type itself
    private static boolean hasSealedAncestor(Class<?> type) {
        if (type.isSealed()) {
            return true;
        }
        for (Class<?> parent : type.getInterfaces()) {
            if (hasSealedAncestor(parent)) {
                return true;
            }
        }
        Class<?> superclass = type.getSuperclass();
        return superclass != null && hasSealedAncestor(superclass);
    }

    // The sealed-ancestor check in find gates this fallback. Consider only introspected types assignable to the declared
    // type; matching is by name and does not inspect the permits clause.
    @Nullable
    private Class<?> findPermitted(TypeDefinition<?> objectType, Class<?> sealedClass, MappingContext mappingContext) {
        Class<?> found = findPermitted(objectType, registry.getAssignableTypeClassCandidates(sealedClass), mappingContext);
        // an object type that a hand-written class implements has no class of its own: its contract, a permitted interface
        return found != null ? found : findPermitted(objectType, registry.getContractCandidates().stream()
                .filter(it -> sealedClass.isAssignableFrom(registry.getCandidateClass(it.className())))
                .toList(), mappingContext);
    }

    // The contract of an object type that a hand-written class implements, where the declared type is not sealed: an introspected
    // interface that is assignable to the declared type and declares the name with @GraphQLType(name), which is how the code
    // generator names the open interface of a renamed model. Only a declared name matches, never a simple name, because an
    // interface has no naming convention and the declared type is not a closed set of permitted subtypes.
    @Nullable
    private Class<?> findDeclaredContract(TypeDefinition<?> objectType, Class<?> declaredClass, MappingContext mappingContext) {
        return findPermitted(objectType, registry.getContractCandidates().stream()
                .filter(it -> !it.declaredName().isEmpty())
                .filter(it -> declaredClass.isAssignableFrom(registry.getCandidateClass(it.className())))
                .toList(), mappingContext);
    }

    @Nullable
    private Class<?> findPermitted(TypeDefinition<?> objectType, List<TypeClassDerivation.Candidate> permitted,
                                   MappingContext mappingContext) {
        List<String> matches = TypeClassDerivation.matchingPermitted(objectType.getName(), permitted);
        if (matches.size() > 1) {
            throw new AmbiguousTypeClassException(mappingContext, objectType.getName(), matches);
        }
        return matches.isEmpty() ? null : registry.getCandidateClass(matches.get(0));
    }
}

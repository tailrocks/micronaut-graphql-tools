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
package io.micronaut.graphql.tools.internal.model;

import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.binding.internal.rules.TypeClassDerivation;
import io.micronaut.graphql.tools.internal.exceptions.mapping.ClassNotIntrospectedException;
import io.micronaut.graphql.tools.internal.exceptions.implementation.ImplementationNotFoundException;
import io.micronaut.graphql.tools.internal.exceptions.implementation.IncorrectImplementationException;
import io.micronaut.graphql.tools.internal.exceptions.implementation.MultipleImplementationsFoundException;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import io.micronaut.graphql.tools.mapping.MappingContext;

/** Looks up the bean introspections of the classes that the binding maps. */
@Internal
public final class GraphQLBeanIntrospectionRegistry {

    private final Map<Class<?>, BeanIntrospection<Object>> typeIntrospections = new HashMap<>();

    private final Map<Class<?>, List<Class<?>>> interfaceToImplementation = new HashMap<>();

    private final Map<Class<?>, Class<?>> implementationToInterface = new HashMap<>();

    private final Map<Class<?>, String> declaredNames = new HashMap<>();

    private List<Class<?>> introspectedClasses;

    private List<TypeClassDerivation.Candidate> typeClassCandidates;

    private List<TypeClassDerivation.Candidate> namedTypeClassCandidates;

    private final Map<Class<?>, List<TypeClassDerivation.Candidate>> assignableTypeClassCandidates = new HashMap<>();

    private List<TypeClassDerivation.Candidate> contractCandidates;

    private final Map<String, Class<?>> candidateClasses = new HashMap<>();

    private boolean typeIntrospectionsLoaded = false;

    public GraphQLBeanIntrospectionRegistry() {
    }

    private void loadTypeIntrospections() {
        if (typeIntrospectionsLoaded) {
            return;
        }

        typeIntrospections.clear();
        interfaceToImplementation.clear();

        for (BeanIntrospection<Object> introspection : BeanIntrospector.SHARED.findIntrospections(GraphQLType.class)) {
            if (introspection.getBeanType().isAnnotation()) {
                // The annotation type that carries @GraphQLType as a meta-annotation is not a GraphQL type: its
                // users are. Groovy's compile-time processing introspects such an annotation declaration (it has
                // the @Introspected stereotype), Java and Kotlin do not. Taking it for a model class makes the
                // annotation an unassignable implementation of the contract interface.
                continue;
            }

            typeIntrospections.put(introspection.getBeanType(), introspection);

            AnnotationValue<GraphQLType> annotationValue = introspection.getAnnotation(GraphQLType.class);
            annotationValue.stringValue("name").filter(it -> !it.isEmpty())
                    .ifPresent(it -> declaredNames.put(introspection.getBeanType(), it));
            Class<?> modelInterface = annotationValue.get(AnnotationMetadata.VALUE_MEMBER, Class.class).get();

            if (modelInterface.isInterface()) {
                interfaceToImplementation.putIfAbsent(modelInterface, new ArrayList<>());
                interfaceToImplementation.get(modelInterface).add(introspection.getBeanType());

                implementationToInterface.put(introspection.getBeanType(), modelInterface);
            }
        }

        typeIntrospectionsLoaded = true;
    }

    public BeanIntrospection<Object> getGraphQlTypeBeanIntrospection(
            MappingContext mappingContext,
            Class<?> clazz
    ) {
        loadTypeIntrospections();

        Class<?> contractClass = clazz.isInterface() ? clazz : implementationToInterface.get(clazz);

        if (contractClass != null) {
            Optional<BeanIntrospection<Object>> contractIntrospection = findContractIntrospection(contractClass);

            if (contractIntrospection.isPresent()) {
                for (Class<?> implementationClass
                        : interfaceToImplementation.getOrDefault(contractClass, List.of())) {
                    if (!contractClass.isAssignableFrom(implementationClass)) {
                        throw new IncorrectImplementationException(mappingContext, contractClass, implementationClass);
                    }
                }

                return contractIntrospection.get();
            }
        }

        if (clazz.isInterface()) {
            if (!interfaceToImplementation.containsKey(clazz)) {
                throw new ImplementationNotFoundException(mappingContext, clazz);
            }

            if (interfaceToImplementation.get(clazz).size() > 1) {
                throw new MultipleImplementationsFoundException(
                        mappingContext,
                        clazz,
                        interfaceToImplementation.get(clazz)
                );
            }

            Class<?> implementationClass = interfaceToImplementation.get(clazz).get(0);

            if (!clazz.isAssignableFrom(implementationClass)) {
                throw new IncorrectImplementationException(mappingContext, clazz, implementationClass);
            }

            return typeIntrospections.get(implementationClass);
        } else {
            if (!typeIntrospections.containsKey(clazz)) {
                return (BeanIntrospection<Object>) BeanIntrospector.SHARED.findIntrospection(clazz).orElseThrow(() -> {
                    throw new ClassNotIntrospectedException(mappingContext, clazz, GraphQLType.class);
                });
            }

            return typeIntrospections.get(clazz);
        }
    }

    private Optional<BeanIntrospection<Object>> findContractIntrospection(Class<?> interfaceClass) {
        BeanIntrospection<Object> introspection = typeIntrospections.get(interfaceClass);

        if (introspection != null) {
            return Optional.of(introspection);
        }

        return BeanIntrospector.SHARED.findIntrospection((Class<Object>) interfaceClass);
    }

    public List<Class<?>> getImplementationClasses(Class<?> interfaceClass) {
        loadTypeIntrospections();

        return interfaceToImplementation.getOrDefault(interfaceClass, List.of());
    }

    public synchronized List<Class<?>> getIntrospectedClasses() {
        if (introspectedClasses == null) {
            introspectedClasses = BeanIntrospector.SHARED.findIntrospectedTypes(reference -> true).stream()
                    .filter(GraphQLBeanIntrospectionRegistry::isConcreteClass)
                    .toList();
        }
        return introspectedClasses;
    }

    /**
     * @param declaredType a class whose assignable introspections can represent its members
     * @return concrete class candidates assignable to the declared type
     */
    public synchronized List<TypeClassDerivation.Candidate> getAssignableTypeClassCandidates(Class<?> declaredType) {
        return assignableTypeClassCandidates.computeIfAbsent(declaredType, type -> getTypeClassCandidates().stream()
                .filter(it -> type.isAssignableFrom(getCandidateClass(it.className())))
                .toList());
    }

    /**
     * @return concrete classes that declare a GraphQL type name, without scanning unrelated introspections
     */
    public synchronized List<TypeClassDerivation.Candidate> getNamedTypeClassCandidates() {
        if (namedTypeClassCandidates == null) {
            loadTypeIntrospections();
            namedTypeClassCandidates = declaredNames.entrySet().stream()
                    .filter(it -> isConcreteClass(it.getKey()))
                    .map(it -> {
                        Class<?> type = it.getKey();
                        candidateClasses.put(type.getName(), type);
                        return new TypeClassDerivation.Candidate(type.getName(), type.getSimpleName(), it.getValue());
                    })
                    .toList();
        }
        return namedTypeClassCandidates;
    }

    /**
     * @return the classes that can stand for an object type by derivation: the introspected classes that are not
     * abstract, with the name that {@code @GraphQLType(name)} declares. Read once, from the introspection metadata
     */
    public synchronized List<TypeClassDerivation.Candidate> getTypeClassCandidates() {
        if (typeClassCandidates == null) {
            loadTypeIntrospections();
            List<Class<?>> classes = getIntrospectedClasses();
            classes.forEach(it -> candidateClasses.put(it.getName(), it));
            typeClassCandidates = classes.stream()
                    .map(it -> new TypeClassDerivation.Candidate(it.getName(), it.getSimpleName(),
                            declaredNames.getOrDefault(it, "")))
                    .toList();
        }
        return typeClassCandidates;
    }

    private static boolean isConcreteClass(Class<?> type) {
        return !type.isInterface() && !Modifier.isAbstract(type.getModifiers());
    }

    /**
     * @return the introspected interfaces that are not sealed: the contract of an object type that a hand-written class
     * implements. Read once, from the introspection metadata
     */
    public synchronized List<TypeClassDerivation.Candidate> getContractCandidates() {
        if (contractCandidates == null) {
            loadTypeIntrospections();
            List<Class<?>> contracts = BeanIntrospector.SHARED.findIntrospectedTypes(reference -> true).stream()
                    .filter(it -> it.isInterface() && !it.isSealed())
                    .<Class<?>>map(it -> it)
                    .toList();
            contracts.forEach(it -> candidateClasses.put(it.getName(), it));
            contractCandidates = contracts.stream()
                    .map(it -> new TypeClassDerivation.Candidate(it.getName(), it.getSimpleName(),
                            declaredNames.getOrDefault(it, "")))
                    .toList();
        }
        return contractCandidates;
    }

    /**
     * @param className the binary name of a class returned by a type-class or contract candidate lookup
     * @return the class
     */
    public synchronized Class<?> getCandidateClass(String className) {
        if (!candidateClasses.containsKey(className)) {
            getTypeClassCandidates();
            getContractCandidates();
        }
        return candidateClasses.get(className);
    }

    public Class getInterfaceClass(Class implementationClass) {
        loadTypeIntrospections();

        return implementationToInterface.getOrDefault(implementationClass, implementationClass);
    }

}

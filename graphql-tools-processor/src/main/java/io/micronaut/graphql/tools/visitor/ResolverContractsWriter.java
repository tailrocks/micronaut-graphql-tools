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
package io.micronaut.graphql.tools.visitor;

import io.micronaut.core.annotation.AnnotationClassValue;
import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames;
import io.micronaut.graphql.tools.binding.internal.model.ResolverMarkers;
import io.micronaut.graphql.tools.binding.internal.rules.ResolverClassRules;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.ElementQuery;
import io.micronaut.inject.ast.MethodElement;
import io.micronaut.inject.ast.ParameterElement;
import io.micronaut.inject.visitor.VisitorContext;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Writes what a resolver class inherits into its annotation metadata, as {@code @ResolverContracts}: the contracts of a
 * type resolver, the root operations of its marker interfaces and the methods of its contract interfaces, each with the operations and
 * the source type of its contract. The
 * startup reads them from the bean definition and never looks at the class hierarchy by reflection. A contract is a type of the hierarchy, the class itself included, that declares
 * {@code @GraphQLTypeResolver}; it is recorded with the model class of that annotation, in the order of the binary name of
 * the contract.
 */
final class ResolverContractsWriter {

    private static final String CONTRACTS = "io.micronaut.graphql.tools.binding.internal.meta.ResolverContracts";
    private static final String SECURED = "io.micronaut.security.annotation.Secured";

    private ResolverContractsWriter() {
    }

    /**
     * @param element a class
     * @return whether the class is a resolver, directly or through a supertype, that can be a bean: a bean class, or a
     * concrete class that a factory method can expose, which carries no scope annotation of its own
     */
    static boolean applies(ClassElement element) {
        return (element.hasStereotype(AnnotationNames.TYPE_RESOLVER) || element.hasStereotype(AnnotationNames.ROOT_RESOLVER))
                && (ElementTypeModel.isBeanClass(element) || ElementTypeModel.isConcreteClass(element));
    }

    /**
     * Writes the contracts of the class, when it has any.
     *
     * @param element a class for which {@link #applies} holds
     * @param context the context that an error of a guard that cannot be attached is reported to, whatever the checks are
     */
    static void write(ClassElement element, VisitorContext context) {
        copyContractGuards(element, context);
        copyContractCoordinates(element);
        // contract binary name -> model class name
        TreeMap<String, String> contracts = new TreeMap<>();
        Deque<ClassElement> types = new ArrayDeque<>(List.of(element));
        Set<String> visited = new HashSet<>();
        while (!types.isEmpty()) {
            ClassElement type = types.poll();
            if (!visited.add(type.getName()) || type.getName().equals("java.lang.Object")) {
                continue;
            }
            type.findDeclaredAnnotation(AnnotationNames.TYPE_RESOLVER).ifPresent(annotation -> {
                String model = modelClass(annotation);
                if (model != null) {
                    contracts.put(type.getName(), model);
                }
            });
            type.getSuperType().ifPresent(types::add);
            types.addAll(type.getInterfaces());
        }
        // the marker TypeResolver<T> names its source type by its type argument
        ResolverMarkers markers = MarkerAnalysis.of(element);
        if (markers.sourceType() != null) {
            contracts.put(AnnotationNames.TYPE_RESOLVER_MARKER, markers.sourceType());
        }
        List<String> methods = markers.contractMethods() == null ? List.of()
                : markers.contractMethods().stream().map(ResolverMarkers.ContractMethod::encode).toList();
        if (contracts.isEmpty() && markers.operations().isEmpty() && methods.isEmpty()) {
            return;
        }
        List<AnnotationClassValue<?>> models = new ArrayList<>();
        contracts.values().forEach(model -> models.add(new AnnotationClassValue<>(model)));
        element.annotate(CONTRACTS, builder -> builder
                .member("value", models.toArray(new AnnotationClassValue<?>[0]))
                .member("declaredBy", contracts.keySet().toArray(new String[0]))
                .member("operations", markers.operations().toArray(new String[0]))
                .member("contractMethods", methods.toArray(new String[0])));
    }

    /**
     * Writes the {@code @Secured} of a contract method onto the method that implements it for the bean, when the compiler's
     * own merge of the two did not. Under kapt the stub of a {@code suspend} method differs from the stub of its contract
     * in the type arguments of the {@code Continuation} parameter (a class or contract marked
     * {@code @JvmSuppressWildcards} makes them differ), Micronaut then treats the two as unrelated methods, and a guard that
     * only the contract declares would be dropped, leaving the field open. The methods are matched on the name and the
     * erased parameter types, which the stubs share, or by Micronaut's own override test (a generic contract).
     * <p>
     * The implementation is searched in all the methods of the bean, the inherited ones included: the executable method of
     * a bean that inherits the implementation of a contract is the method of the superclass, and its metadata is the one
     * that is annotated. Only an annotation of the method itself counts as a guard of the implementation, never one of its
     * class; an implementation that declares its own {@code @Secured} keeps it, as the merge of the compiler gives it.
     * <p>
     * A contract method with a guard for which no implementation can be found fails the compilation: a guard is never
     * left off silently, unless the class is an {@code @Introduction} interface, whose abstract methods are implemented by the
     * advice: a redeclaration of a contract method is matched like an implementation, and a method that is not redeclared is the
     * contract method itself, and two inherited contract methods with different guards fail the compilation like the ones of a class. Two contract methods with different guards that one method
     * implements fail the compilation as well, unless that method declares its own {@code @Secured}: the processor cannot keep
     * both guards (one would be dropped) and cannot merge them (the roles are alternatives, so the union admits more than either
     * contract). A contract that another one extends and re-declares the method of is overridden: the guard of the nearest
     * declaration wins, so the different guards of such a chain are no conflict. An {@code @Introduction} interface that
     * redeclares the method with a {@code @Secured} of its own resolves the conflict of the contracts it inherits, as the
     * guard on the implementing method of a class does.
     */
    private static void copyContractGuards(ClassElement element, VisitorContext context) {
        List<GuardedMethod> guards = new ArrayList<>();
        Deque<ClassElement> types = new ArrayDeque<>(element.getInterfaces());
        element.getSuperType().ifPresent(types::add);
        Set<String> visited = new HashSet<>();
        while (!types.isEmpty()) {
            ClassElement type = types.poll();
            if (!visited.add(type.getName()) || type.getName().equals("java.lang.Object")) {
                continue;
            }
            if (type.isInterface()) {
                for (MethodElement method : type.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance().onlyDeclared())) {
                    if (method.isPrivate()) {
                        continue;
                    }
                    method.findDeclaredAnnotation(SECURED).ifPresent(guard -> guards.add(new GuardedMethod(type, method, guard)));
                }
            }
            type.getSuperType().ifPresent(types::add);
            types.addAll(type.getInterfaces());
        }
        if (guards.isEmpty()) {
            return;
        }
        Set<GuardedMethod> implemented = new HashSet<>();
        // the methods that an @Introduction interface redeclares with a @Secured of its own: the guard of the interface settles the
        // contracts of such a method, so the contract methods it inherits are not compared with each other
        List<MethodElement> ownGuarded = element.isInterface()
                ? element.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance().onlyDeclared()).stream()
                        .filter(method -> !method.isPrivate() && method.hasDeclaredAnnotation(SECURED)).toList()
                : List.of();
        for (MethodElement method : element.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance())) {
            // the abstract methods of an @Introduction interface are the advised ones, which implement the contracts
            if (method.isAbstract() && !element.isInterface()) {
                continue;
            }
            List<GuardedMethod> contracts = guards.stream()
                    .filter(guarded -> signature(guarded.method()).equals(signature(method)) || method.overrides(guarded.method()))
                    .toList();
            implemented.addAll(contracts);
            // the method that an @Introduction interface inherits without a redeclaration is a contract method itself, whose own
            // guard is one of the contracts to compare, not a guard that the interface chose
            boolean inheritedByInterface = element.isInterface() && !method.getDeclaringType().getName().equals(element.getName());
            if (contracts.isEmpty() || (!inheritedByInterface && method.hasDeclaredAnnotation(SECURED))
                    || (inheritedByInterface && redeclaredWithGuard(ownGuarded, method))) {
                continue;
            }
            contracts = nearest(contracts);
            GuardedMethod first = contracts.get(0);
            Optional<GuardedMethod> other = contracts.stream().filter(guarded -> !roles(guarded).equals(roles(first))).findFirst();
            if (other.isPresent()) {
                context.fail("[graphql-tools] The contract methods " + first.owner().getName() + "#" + first.method().getName() + " and "
                        + other.get().owner().getName() + "#" + other.get().method().getName() + " of " + element.getName()
                        + " are implemented by one method and guarded with different @Secured values (" + roles(first) + " and "
                        + roles(other.get()) + "). The processor keeps neither of them and does not merge them, because the roles of a "
                        + "@Secured are alternatives and the merge would admit more than either contract does. Declare the @Secured "
                        + "that the method needs on the method itself", element);
                continue;
            }
            if (inheritedByInterface && method.hasDeclaredAnnotation(SECURED)) {
                continue;
            }
            method.annotate(first.guard());
        }
        if (element.isInterface()) {
            // an @Introduction interface is advised on its abstract methods: a contract method that it does not redeclare is the
            // advised method itself and keeps its guard, and a redeclaration was matched above
            return;
        }
        for (GuardedMethod guarded : guards) {
            if (!implemented.contains(guarded)) {
                context.fail("[graphql-tools] The contract method " + guarded.owner().getName() + "#"
                        + guarded.method().getName() + " of " + element.getName() + " is guarded with @Secured, but the processor found no method "
                        + "of the class that implements it, so it cannot attach the guard to the method that the field calls. "
                        + "Implement the method in the class or in a superclass with the same parameter types", element);
            }
        }
    }

    /**
     * Writes the {@code @GraphQLSchemaCoordinate} of a contract method onto the method that overrides it, when the compiler's
     * own merge of the two did not. Under kapt the stub of a {@code suspend} method that returns a generic type differs from the
     * stub of its contract in the type arguments of the {@code Continuation} parameter (the generated contracts are marked
     * {@code @JvmSuppressWildcards}), Micronaut then treats the two as unrelated methods, and the override would bind no field
     * when the coordinate names a field other than the method. The methods are matched on the name and the erased parameter
     * types, which the stubs share. The override keeps a coordinate that it declares or inherits. The copy is all or nothing for the
     * class, because a class with one coordinate binds only the methods that have one. Nothing is written, and every method binds
     * as it did without the copy, when
     * <ul>
     * <li>a contract method finds no override (a type variable in a parameter type erases differently in the stubs),</li>
     * <li>the contracts of a method disagree on the coordinate (the nearest declaration wins), or</li>
     * <li>a method of the class, of a contract or not, would be left without a coordinate: it binds the field of its own name, and
     * the copy would switch the class to coordinates, where it binds nothing. A method whose name a contract gives to other fields
     * only (it names no field itself) is no such method.</li>
     * </ul>
     */
    private static void copyContractCoordinates(ClassElement element) {
        List<GuardedMethod> coordinates = new ArrayList<>();
        Deque<ClassElement> types = new ArrayDeque<>(element.getInterfaces());
        element.getSuperType().ifPresent(types::add);
        Set<String> visited = new HashSet<>();
        while (!types.isEmpty()) {
            ClassElement type = types.poll();
            if (!visited.add(type.getName()) || type.getName().equals("java.lang.Object")) {
                continue;
            }
            if (type.isInterface()) {
                for (MethodElement method : type.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance().onlyDeclared())) {
                    if (!method.isPrivate()) {
                        method.findDeclaredAnnotation(AnnotationNames.SCHEMA_COORDINATE)
                                .ifPresent(coordinate -> coordinates.add(new GuardedMethod(type, method, coordinate)));
                    }
                }
            }
            type.getSuperType().ifPresent(types::add);
            types.addAll(type.getInterfaces());
        }
        if (coordinates.isEmpty() || element.isInterface()) {
            return;
        }
        // Every contract method must find its override, and the contracts of a method must agree, before anything is written: a
        // class with one coordinate binds only the methods that have one, so a partial copy would unbind a method that binds by name.
        Set<GuardedMethod> matched = new HashSet<>();
        Map<MethodElement, AnnotationValue<?>> copies = new LinkedHashMap<>();
        List<MethodElement> methods = element.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance()).stream()
                .filter(method -> !method.isAbstract()).toList();
        for (GuardedMethod declared : coordinates) {
            // a type variable parameter matches by name and arity; two candidates are no match, because one of them is not the override
            if (hasTypeVariableParameter(declared.method()) && methods.stream().filter(method -> variableMatch(declared.method(), method)).count() > 1) {
                return;
            }
        }
        // the names that a contract gives to other fields, so that a method of that name binds no field of its own name
        Set<String> renamed = new HashSet<>();
        for (GuardedMethod declared : coordinates) {
            if (!namesOwnField(declared)) {
                renamed.add(declared.method().getName());
            }
        }
        List<MethodElement> uncovered = new ArrayList<>();
        for (MethodElement method : methods) {
            List<GuardedMethod> contracts = coordinates.stream()
                    .filter(declared -> signature(declared.method()).equals(signature(method)) || method.overrides(declared.method())
                            || variableMatch(declared.method(), method))
                    .toList();
            matched.addAll(contracts);
            if (contracts.isEmpty() && bindsByName(method, renamed)) {
                uncovered.add(method);
            }
            if (contracts.isEmpty() || method.hasAnnotation(AnnotationNames.SCHEMA_COORDINATE)) {
                continue;
            }
            List<GuardedMethod> nearest = nearest(contracts);
            if (nearest.stream().map(declared -> declared.guard().stringValue("value")).distinct().count() != 1) {
                return;
            }
            copies.put(method, nearest.get(0).guard());
        }
        if (matched.size() == coordinates.size() && uncovered.isEmpty()) {
            for (Map.Entry<MethodElement, AnnotationValue<?>> copy : copies.entrySet()) {
                copy.getKey().annotate(copy.getValue());
            }
        }
    }

    private static boolean redeclaredWithGuard(List<MethodElement> ownGuarded, MethodElement inherited) {
        return ownGuarded.stream().anyMatch(own -> signature(own).equals(signature(inherited)) || own.overrides(inherited));
    }

    private static List<GuardedMethod> nearest(List<GuardedMethod> contracts) {
        return contracts.stream()
                .filter(guarded -> contracts.stream().noneMatch(other -> inherits(other.owner(), guarded.owner().getName())))
                .toList();
    }

    private static boolean inherits(ClassElement type, String ancestor) {
        Deque<ClassElement> pending = new ArrayDeque<>(type.getInterfaces());
        type.getSuperType().ifPresent(pending::add);
        Set<String> visited = new HashSet<>();
        while (!pending.isEmpty()) {
            ClassElement next = pending.poll();
            if (next.getName().equals(ancestor)) {
                return true;
            }
            if (visited.add(next.getName())) {
                next.getSuperType().ifPresent(pending::add);
                pending.addAll(next.getInterfaces());
            }
        }
        return false;
    }

    private static List<String> roles(GuardedMethod guarded) {
        return Arrays.stream(guarded.guard().stringValues()).sorted().distinct().toList();
    }

    private static boolean namesOwnField(GuardedMethod contract) {
        String coordinate = contract.guard().stringValue("value").orElse("");
        return coordinate.substring(coordinate.indexOf('.') + 1).equals(contract.method().getName());
    }

    /**
     * @param method a method of a bean that no contract coordinate covers
     * @param renamed the names that a contract gives to fields of other names
     * @return whether the method binds the field of its own name when the class binds by name: it has no coordinate of its own, is not
     * ignored, is no lifecycle callback and no method of {@code Object}, and no contract renames its name
     */
    private static boolean bindsByName(MethodElement method, Set<String> renamed) {
        return !method.hasAnnotation(AnnotationNames.SCHEMA_COORDINATE) && !method.hasAnnotation(AnnotationNames.IGNORE)
                && !method.getDeclaringType().getName().equals("java.lang.Object") && !method.isPrivate() && !renamed.contains(method.getName())
                && !ResolverClassRules.isLifecycle(method::hasAnnotation);
    }

    private static boolean hasTypeVariableParameter(MethodElement method) {
        return Arrays.stream(method.getParameters()).anyMatch(parameter -> parameter.getType().isGenericPlaceholder());
    }

    /**
     * @param contract a contract method that has a type variable among its parameter types
     * @param method a method of the bean
     * @return whether the method has the name and the arity of the contract method, and the parameter types of the contract method
     * everywhere but at its type variables, which the stub of an override erases differently
     */
    private static boolean variableMatch(MethodElement contract, MethodElement method) {
        ParameterElement[] expected = contract.getParameters();
        ParameterElement[] actual = method.getParameters();
        if (!hasTypeVariableParameter(contract) || !contract.getName().equals(method.getName()) || expected.length != actual.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if (!expected[i].getType().isGenericPlaceholder() && !signature(expected[i]).equals(signature(actual[i]))) {
                return false;
            }
        }
        return true;
    }

    private static String signature(ParameterElement parameter) {
        return parameter.getType().getName() + "[]".repeat(parameter.getType().getArrayDimensions());
    }

    private static String signature(MethodElement method) {
        StringBuilder out = new StringBuilder(method.getName()).append('(');
        for (ParameterElement parameter : method.getParameters()) {
            out.append(parameter.getType().getName()).append("[]".repeat(parameter.getType().getArrayDimensions())).append(',');
        }
        return out.append(')').toString();
    }

    @Nullable
    private static String modelClass(AnnotationValue<?> annotation) {
        AnnotationClassValue<?>[] values = annotation.annotationClassValues("value");
        // the annotation on the marker TypeResolver has no source type: its value is the default, void
        return values.length == 0 || values[0].getName().equals("void") ? null : values[0].getName();
    }

    private record GuardedMethod(ClassElement owner, MethodElement method, AnnotationValue<?> guard) {
    }
}

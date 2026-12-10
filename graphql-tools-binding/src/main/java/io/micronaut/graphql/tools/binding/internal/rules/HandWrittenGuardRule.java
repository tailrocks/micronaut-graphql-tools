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
package io.micronaut.graphql.tools.binding.internal.rules;

import graphql.language.AstPrinter;
import graphql.language.Directive;
import graphql.language.FieldDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.SourceLocation;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import io.micronaut.graphql.tools.binding.internal.finding.SchemaLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The rule for a Kotlin class that serves a field of an object type through a property it inherits from Kotlin interfaces. The
 * annotation of an interface getter does not reliably reach the property of an implementing class (kapt inherits it, KSP does not,
 * and the generator leaves out an annotated repeat of a property in a plain interface), so the class has to declare the guard on its
 * own property. The compile-time check and the startup call this one function with the same facts, so they reach one verdict.
 *
 * <p>The guard is required when (A) an {@code @Introspected} interface above the class declares the property with a
 * non-excluded annotation, or (B) a schema interface repeats the field that it inherits from another schema interface and adds or
 * changes a directive on it. The class passes when its own declaration of the property carries every annotation type of (A) and,
 * for (B), at least one non-excluded annotation. Only the annotation type is compared, never its value.</p>
 */
@Internal
public final class HandWrittenGuardRule {

    /** The directives that the GraphQL specification defines; they are never a guard. */
    private static final Set<String> BUILT_IN_DIRECTIVES = Set.of("deprecated", "specifiedBy", "oneOf", "include", "skip");

    private static final Set<String> EXCLUDED_SIMPLE_NAMES = Set.of("Nullable", "NonNull", "Nonnull", "NotNull", "GraphQLField",
            "Deprecated");

    private HandWrittenGuardRule() {
    }

    /**
     * One Kotlin interface above the class.
     *
     * @param interfaceName the binary name of the interface
     * @param annotations   the names of the annotation types that the property carries where the interface declares it
     */
    public record InterfaceProperty(String interfaceName, Set<String> annotations) {
    }

    /**
     * @param annotation the name of an annotation type
     * @return whether the annotation can be a guard: it is not a nullability annotation, {@code @GraphQLField}, {@code @Deprecated}, a
     * Kotlin annotation or an annotation of JetBrains
     */
    public static boolean isGuardCandidate(String annotation) {
        String simple = annotation.substring(annotation.lastIndexOf('.') + 1);
        return !EXCLUDED_SIMPLE_NAMES.contains(simple) && !annotation.startsWith("kotlin.")
                && !annotation.startsWith("org.jetbrains.annotations.");
    }

    /**
     * @param schema     the type definitions of the schema
     * @param typeName   the object type that the class serves
     * @param fieldName  the field that a property of the class serves
     * @param className  the binary name of the class
     * @param interfaces the {@code @Introspected} Kotlin interfaces above the class (transitively) that declare the property
     * @param own        the names of the annotation types that the class declares on its own property, never inherited ones
     * @return the finding, or {@code null} when the class declares what it must
     */
    @Nullable
    public static Finding check(TypeDefinitionRegistry schema, String typeName, String fieldName, String className,
                                List<InterfaceProperty> interfaces, Set<String> own) {
        Set<String> required = new TreeSet<>();
        List<String> carriers = new ArrayList<>();
        for (InterfaceProperty it : interfaces) {
            List<String> guards = it.annotations().stream().filter(HandWrittenGuardRule::isGuardCandidate).toList();
            if (!guards.isEmpty()) {
                required.addAll(guards);
                carriers.add(it.interfaceName());
            }
        }
        Added added = added(schema, typeName, fieldName);
        if (required.isEmpty() && added == null) {
            return null;
        }
        Set<String> declared = new TreeSet<>(own.stream().filter(HandWrittenGuardRule::isGuardCandidate).toList());
        boolean missing = !declared.containsAll(required) || added != null && declared.isEmpty();
        if (!missing) {
            return null;
        }
        String coordinate = typeName + "." + fieldName;
        List<String> evidence = new ArrayList<>();
        if (!required.isEmpty()) {
            evidence.add("carry " + String.join(", ", required.stream().map(it -> "@" + it.substring(it.lastIndexOf('.') + 1)).toList())
                    + " (" + String.join(", ", carriers) + ")");
        }
        if (added != null) {
            evidence.add("apply " + String.join(", ", added.directives()) + " to " + added.interfaceName() + "." + fieldName
                    + " in the schema");
        }
        return new Finding(BindingCode.HAND_WRITTEN_GUARD_NOT_DECLARED.getCode(), coordinate,
                "the Kotlin class " + className + " serves " + coordinate + " through a property it inherits from interfaces that "
                        + String.join(" and ", evidence) + ", and does not declare a guard on the property itself; a hand-written "
                        + "class does not reliably inherit an interface guard.", null, null, location(schema, typeName, fieldName),
                "declare the guard on the property, for example @get:Secured(...) override val " + fieldName);
    }

    private record Added(String interfaceName, List<String> directives) {
    }

    // a schema interface that repeats the field it inherits and adds or changes a directive on it: the generator leaves the
    // repeat out of a plain interface, so no annotation says so
    @Nullable
    private static Added added(TypeDefinitionRegistry schema, String typeName, String fieldName) {
        if (!(schema.getType(typeName).orElse(null) instanceof ObjectTypeDefinition object)) {
            return null;
        }
        Map<String, InterfaceTypeDefinition> above = closure(schema, object.getImplements());
        for (InterfaceTypeDefinition candidate : above.values()) {
            FieldDefinition field = field(candidate, fieldName);
            if (field == null) {
                continue;
            }
            Set<String> inherited = new LinkedHashSet<>();
            boolean repeats = false;
            for (InterfaceTypeDefinition parent : closure(schema, candidate.getImplements()).values()) {
                FieldDefinition parentField = field(parent, fieldName);
                if (parentField != null) {
                    repeats = true;
                    inherited.addAll(directives(parentField));
                }
            }
            if (!repeats) {
                continue;
            }
            List<String> added = directives(field).stream().filter(it -> !inherited.contains(it)).toList();
            if (!added.isEmpty()) {
                return new Added(candidate.getName(), added);
            }
        }
        return null;
    }

    private static Map<String, InterfaceTypeDefinition> closure(TypeDefinitionRegistry schema, List<Type> supertypes) {
        Map<String, InterfaceTypeDefinition> found = new LinkedHashMap<>();
        List<Type> pending = new ArrayList<>(supertypes);
        while (!pending.isEmpty()) {
            Type next = pending.remove(pending.size() - 1);
            if (next instanceof TypeName name && !found.containsKey(name.getName())
                    && schema.getType(name.getName()).orElse(null) instanceof InterfaceTypeDefinition definition) {
                found.put(name.getName(), definition);
                pending.addAll(definition.getImplements());
            }
        }
        return found;
    }

    @Nullable
    private static FieldDefinition field(InterfaceTypeDefinition type, String name) {
        return type.getFieldDefinitions().stream().filter(it -> it.getName().equals(name)).findFirst().orElse(null);
    }

    private static List<String> directives(FieldDefinition field) {
        return field.getDirectives().stream().filter(it -> !BUILT_IN_DIRECTIVES.contains(it.getName()))
                .map(HandWrittenGuardRule::print).sorted().toList();
    }

    private static String print(Directive directive) {
        return AstPrinter.printAstCompact(directive);
    }

    @Nullable
    private static SchemaLocation location(TypeDefinitionRegistry schema, String typeName, String fieldName) {
        if (!(schema.getType(typeName).orElse(null) instanceof ObjectTypeDefinition object)) {
            return null;
        }
        SourceLocation at = object.getFieldDefinitions().stream().filter(it -> it.getName().equals(fieldName)).findFirst()
                .map(FieldDefinition::getSourceLocation).orElse(null);
        if (at != null && at.getLine() > 0) {
            return new SchemaLocation(at.getSourceName() == null ? "schema" : at.getSourceName(), at.getLine(), at.getColumn());
        }
        return null;
    }
}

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

import graphql.language.EnumTypeDefinition;
import graphql.language.EnumValueDefinition;
import graphql.language.FieldDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.SourceLocation;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.language.UnionTypeDefinition;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.language.Argument;
import graphql.language.AstPrinter;
import graphql.language.Directive;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import io.micronaut.graphql.tools.binding.internal.finding.SchemaLocation;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames;
import io.micronaut.graphql.tools.binding.internal.model.JClass;
import io.micronaut.graphql.tools.binding.internal.model.JMethod;
import io.micronaut.graphql.tools.binding.internal.model.JProperty;
import io.micronaut.graphql.tools.binding.internal.model.TypeModel;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaModel;
import io.micronaut.graphql.tools.binding.internal.schema.WrapperRules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The rule that derives the Java class of an object type that a union or an interface needs and the dictionary does not
 * name: a class that declares the type with {@code @GraphQLType(name)}, or, where a naming convention is set, a class
 * whose simple name is the convention with the type name in it, or, for a type that a sealed Java type declares, the
 * permitted subclass of that name. The startup and the compile-time checks apply it, so that
 * they reach one verdict.
 */
@Internal
public final class TypeClassDerivation {

    /** The placeholder of the naming convention that stands for the name of the object type. */
    public static final String PLACEHOLDER = "{Type}";

    /** The directives that the GraphQL specification defines; they are never a guard. */
    private static final Set<String> BUILT_IN_DIRECTIVES = Set.of("deprecated", "specifiedBy", "oneOf", "include", "skip");

    private static final Set<String> EXCLUDED_SIMPLE_NAMES = Set.of("Nullable", "NonNull", "Nonnull", "NotNull", "GraphQLField",
            "Deprecated");

    private TypeClassDerivation() {
    }

    /**
     * @param convention the naming convention, or {@code null} or blank for none
     * @return why the convention is not valid, or {@code null} if it is valid or absent
     */
    @Nullable
    public static String validate(@Nullable String convention) {
        if (convention == null || convention.isBlank()) {
            return null;
        }
        int first = convention.indexOf(PLACEHOLDER);
        if (first < 0 || first != convention.lastIndexOf(PLACEHOLDER)) {
            return "the naming convention '" + convention + "' must contain " + PLACEHOLDER + " exactly once, for the name of the object type";
        }
        return null;
    }

    /**
     * @param typeName   the name of an object type
     * @param convention the naming convention, or {@code null} or blank for none
     * @param candidates the classes that can stand for a type
     * @return the binary names of the classes that match the type, sorted
     */
    public static List<String> matching(String typeName, @Nullable String convention, Collection<Candidate> candidates) {
        String conventional = convention == null || convention.isBlank() ? null : convention.strip().replace(PLACEHOLDER, typeName);
        return candidates.stream()
                .filter(it -> it.declaredName().isEmpty() ? it.simpleName().equals(conventional) : it.declaredName().equals(typeName))
                .map(Candidate::className)
                .sorted()
                .toList();
    }

    /**
     * The match inside the permitted subclasses of a sealed type, where the type needs no naming convention: a class that
     * declares the name with {@code @GraphQLType(name)}, or, where it declares none, whose simple name is the type name.
     *
     * @param typeName   the name of an object type
     * @param candidates the permitted subclasses that can stand for a type
     * @return the binary names of the classes that match the type, sorted
     */
    public static List<String> matchingPermitted(String typeName, Collection<Candidate> candidates) {
        return candidates.stream()
                .filter(it -> it.declaredName().isEmpty() ? it.simpleName().equals(typeName) : it.declaredName().equals(typeName))
                .map(Candidate::className)
                .sorted()
                .toList();
    }

    /**
     * @param registry the schema
     * @return the names of the object types that need a class by derivation: the members of a union and the object types
     * that implement an interface
     */
    public static Set<String> neededTypeNames(TypeDefinitionRegistry registry) {
        Set<String> names = new TreeSet<>();
        for (UnionTypeDefinition union : registry.getTypes(UnionTypeDefinition.class)) {
            for (Type<?> member : union.getMemberTypes()) {
                if (member instanceof TypeName name
                        && registry.getType(name.getName()).orElse(null) instanceof ObjectTypeDefinition) {
                    names.add(name.getName());
                }
            }
        }
        for (ObjectTypeDefinition object : registry.getTypes(ObjectTypeDefinition.class)) {
            if (!object.getImplements().isEmpty()) {
                names.add(object.getName());
            }
        }
        return names;
    }

    /**
     * @param typeName the object type
     * @param classes  the binary names of the classes that match it, at least two
     * @return the finding
     */
    public static Finding ambiguity(String typeName, List<String> classes) {
        return new Finding(BindingCode.AMBIGUOUS_TYPE_CLASS.getCode(), typeName,
                "The object type " + typeName + " matches several classes: " + String.join(", ", classes) + ".",
                null, null, null,
                "declare the class with @GraphQLType(name = \"" + typeName + "\") on one class only, rename the others, or map "
                        + typeName + " in the SchemaMappingDictionary, which always wins");
    }

    /**
     * @param registry   the schema
     * @param convention the naming convention, or {@code null}
     * @param candidates the classes that can stand for a type
     * @return one finding for each needed object type that matches several classes, in the order of the type names
     */
    public static List<Finding> ambiguities(TypeDefinitionRegistry registry, @Nullable String convention,
                                            Collection<Candidate> candidates) {
        List<Finding> findings = new ArrayList<>();
        for (String name : neededTypeNames(registry)) {
            List<String> classes = matching(name, convention, candidates);
            if (classes.size() > 1) {
                findings.add(ambiguity(name, classes));
            }
        }
        return findings;
    }

    /**
     * The startup binds the type that a property returns like the one that a method returns: it rejects a wrapper that the
     * field does not take (an {@code Optional} at a non-null field) and a reactive type, because a property is read, never
     * invoked and a {@code Publisher} is only adapted from a method. It also binds the enum that a property ends in, so a
     * constant of that enum without a schema value is a finding of the class, whichever field or interface return reaches it.
     * The arguments of a {@code @GraphQLField} method are bound like those of a resolver method, so a binding failure of an
     * argument type (a primitive at a nullable position) is a finding of the class too, and so are the strict checks that the
     * binding finds (an input property without a field, an enum constant without a value). The startup runs a strict check only
     * after every type bound, so the checks are left out when a property or an argument of the class fails to bind, and when a
     * method of the class is skipped for an ambiguity or an arity mismatch, which the startup throws.
     *
     * @param schema     the schema
     * @param model      the type model
     * @param type       a class with a bean introspection
     * @param declared   the name that {@code @GraphQLType} declares, or empty
     * @param convention the naming convention of the type classes, or {@code null} for none
     * @return a finding for each property whose type does not bind the field, for each argument of a method that does not bind, for
     * each strict check of the arguments of the methods, and for each unbound constant of an enum that a property of an introspected
     * class ends in, for a field of an object type that the class matches, and the input classes that the arguments reach
     */
    public static TypeClassFindings propertyFindings(SchemaModel schema, TypeModel model, JClass type, String declared,
                                                 @Nullable String convention) {
        List<PropertyFinding> findings = new ArrayList<>();
        InputBindingFindings inputs = new InputBindingFindings(schema, model);
        Map<Finding, String> checkFields = new LinkedHashMap<>();
        boolean failed = false;
        String simpleName = type.name().substring(Math.max(type.name().lastIndexOf('.'), type.name().lastIndexOf('$')) + 1);
        for (ObjectTypeDefinition object : schema.registry().getTypes(ObjectTypeDefinition.class)) {
            if (schema.rootTypeNames().contains(object.getName()) || !matchesClass(object.getName(), simpleName, declared, convention)) {
                continue;
            }
            for (JProperty property : type.readableProperties()) {
                if (property.annotations().has(AnnotationNames.IGNORE)) {
                    continue;
                }
                String fieldName = FieldNames.ofMember(property.name(),
                        property.annotations().stringValue(AnnotationNames.FIELD, "value").orElse(null));
                FieldDefinition field = object.getFieldDefinitions().stream()
                        .filter(it -> it.getName().equals(fieldName)).findFirst().orElse(null);
                if (field == null) {
                    continue;
                }
                ReturnVerdict verdict = ResolverClassRules.fieldReturn(model, schema.registry(), property.type(),
                        field.getType(), true, false, false, false);
                String coordinate = object.getName() + "." + fieldName;
                String failure = verdict.firstFailure();
                if (failure == null && verdict.reactive() != ReturnVerdict.Reactive.NONE) {
                    failure = WrapperRules.publisherOnProperty();
                }
                if (failure != null) {
                    failed = true;
                    findings.add(new PropertyFinding(coordinate, new Finding(BindingCode.UNSUPPORTED_RETURN_TYPE.getCode(),
                            coordinate, "the return type of " + property.accessorText() + " cannot be bound to " + coordinate
                            + ": " + failure, null, null, location(schema, coordinate), null), null));
                    continue;
                }
                InputBindingFindings.Leaf leaf = InputBindingFindings.leaf(property.type(), field.getType(), verdict);
                if (leaf != null) {
                    unboundConstants(schema, model, leaf, coordinate, findings);
                }
            }
            failed |= methodArguments(schema, model, type, object, inputs, findings, checkFields);
        }
        if (!failed && !inputs.halted() && inputs.failures().isEmpty()) {
            Map<Finding, String> inputClasses = new LinkedHashMap<>();
            inputs.unmappedInputProperties().forEach(it -> inputClasses.put(it.finding(), it.inputClass()));
            String last = checkFields.isEmpty() ? null : List.copyOf(checkFields.values()).get(checkFields.size() - 1);
            for (Finding check : inputs.checks()) {
                String field = checkFields.getOrDefault(check, last);
                if (field != null) {
                    findings.add(new PropertyFinding(field, check, inputClasses.get(check)));
                }
            }
        }
        return new TypeClassFindings(findings, inputs.inputUses());
    }

    /**
     * The startup binds the arguments of a {@code @GraphQLField} method of a type class like those of a resolver method: each
     * argument type down to the input classes and built-in scalars it reaches, so a primitive at a nullable argument or input
     * field is a finding of the method. A field that a property or another method binds as well is an ambiguity that the
     * startup reports before it binds any argument, and a method with the wrong number of arguments is an
     * {@code argument-mismatch}, so neither is walked here. Both are failures of the class that the startup throws, so the
     * method returns {@code true} for them and the caller holds back the strict checks, as for a binding failure. A class that
     * is not introspected is left to the coverage check of the resolver classes. The strict checks that the walk finds are
     * recorded in {@code checkFields} by the field of the method that reached them, for the caller to report once it knows
     * that nothing failed to bind.
     *
     * @return whether a method of the class that binds a field of the object is skipped for an ambiguity or an arity mismatch
     */
    private static boolean methodArguments(SchemaModel schema, TypeModel model, JClass type, ObjectTypeDefinition object,
                                        InputBindingFindings inputs, List<PropertyFinding> findings,
                                        Map<Finding, String> checkFields) {
        Set<String> propertyNames = new TreeSet<>();
        Map<String, Integer> members = new LinkedHashMap<>();
        // the startup indexes every bean property, a write-only one too, so a method of its name is ambiguous with it
        for (JProperty property : Stream.concat(type.readableProperties().stream(), type.writableProperties().stream()).toList()) {
            if (propertyNames.add(property.name()) && !property.annotations().has(AnnotationNames.IGNORE)) {
                members.merge(property.fieldName(), 1, Integer::sum);
            }
        }
        boolean kotlinAccessors = FieldNames.mayHaveKotlinAccessors(type.annotations().has(AnnotationNames.KOTLIN_SOURCE),
                type.kind() == JClass.Kind.RECORD,
                type.annotations().stringValues(AnnotationNames.ACCESSORS_STYLE, "readPrefixes"),
                type.annotations().stringValues(AnnotationNames.INTROSPECTED, "accessKind"));
        List<JMethod> methods = new ArrayList<>();
        for (JMethod method : type.bindableMethods()) {
            if (!method.annotations().has(AnnotationNames.FIELD) || method.annotations().has(AnnotationNames.IGNORE)) {
                continue;
            }
            String accessed = FieldNames.accessedProperty(method.name(), method.parameters().size(),
                    "void".equals(method.genericReturnType().rawName()) || "java.lang.Void".equals(method.genericReturnType().rawName()),
                    "boolean".equals(method.genericReturnType().rawName()) || "java.lang.Boolean".equals(method.genericReturnType().rawName()));
            String declared = method.annotations().stringValue(AnnotationNames.FIELD, "value").orElse(null);
            if (accessed != null && propertyNames.contains(accessed)
                    || declared != null && kotlinAccessors && isKotlinAccessorOfOwnProperty(type, method, declared)) {
                // the accessor of a property that carries the name renames the property, it binds no field itself
                continue;
            }
            methods.add(method);
            members.merge(fieldNameOf(method), 1, Integer::sum);
        }
        boolean skipped = false;
        for (JMethod method : methods) {
            String fieldName = fieldNameOf(method);
            FieldDefinition field = object.getFieldDefinitions().stream()
                    .filter(it -> it.getName().equals(fieldName)).findFirst().orElse(null);
            if (field == null) {
                continue;
            }
            if (members.get(fieldName) > 1) {
                skipped = true;
                continue;
            }
            ArgumentVerdict verdict = ResolverClassRules.arguments(null, method.parameters(), field.getInputValueDefinitions().stream()
                    .map(InputValueDefinition::getName).toList());
            if (verdict.failure() instanceof ArgumentVerdict.CountMismatch) {
                skipped = true;
                continue;
            }
            String coordinate = object.getName() + "." + fieldName;
            int before = inputs.failures().size();
            Set<Finding> checksBefore = new HashSet<>(inputs.checks());
            for (ArgumentVerdict.Slot slot : verdict.slots()) {
                InputValueDefinition argument = slot.kind() != ArgumentVerdict.SlotKind.ARGUMENT ? null
                        : field.getInputValueDefinitions().stream().filter(it -> it.getName().equals(slot.argument())).findFirst().orElse(null);
                if (argument != null && !inputs.argument(method.signature(), method.parameters().get(slot.parameter()).type(),
                        argument, coordinate + "(" + slot.argument() + ":)")) {
                    break;
                }
            }
            for (Finding finding : inputs.failures().subList(before, inputs.failures().size())) {
                if (!BindingCode.CLASS_NOT_INTROSPECTED.getCode().equals(finding.code())) {
                    findings.add(new PropertyFinding(coordinate, finding, null));
                }
            }
            inputs.checks().stream().filter(it -> !checksBefore.contains(it)).forEach(it -> checkFields.putIfAbsent(it, coordinate));
        }
        return skipped;
    }

    // the rule of the runtime's member index
    private static boolean isKotlinAccessorOfOwnProperty(JClass type, JMethod method, String declared) {
        int parameters = method.parameters().size();
        return type.readableProperties().stream()
                .anyMatch(property -> property.name().equals(declared)
                        && property.annotations().stringValue(AnnotationNames.FIELD, "value").filter(declared::equals).isPresent()
                        && FieldNames.isKotlinAccessor(method.name(), parameters, declared)
                        && property.type().rawName().equals(parameters == 0 ? method.genericReturnType().rawName()
                                : method.parameters().get(0).type().rawName()));
    }

    private static String fieldNameOf(JMethod method) {
        return FieldNames.ofMember(method.name(), method.annotations().stringValue(AnnotationNames.FIELD, "value").orElse(null));
    }

    // the startup binds the enum that a property returns like the one that a method returns, and reports its constants that the
    // schema enum lacks
    private static void unboundConstants(SchemaModel schema, TypeModel model, InputBindingFindings.Leaf leaf, String coordinate,
                                         List<PropertyFinding> findings) {
        if (!(leaf.schemaType() instanceof TypeName name)
                || !(schema.registry().getType(name.getName()).orElse(null) instanceof EnumTypeDefinition definition)
                || leaf.type().array() || leaf.type().primitive()) {
            return;
        }
        JClass enumClass = model.resolve(leaf.type());
        if (enumClass.kind() != JClass.Kind.ENUM || !enumClass.introspected()) {
            return;
        }
        EnumVerdict verdict = EnumTypeRules.check(definition.getEnumValueDefinitions().stream()
                .map(EnumValueDefinition::getName).toList(), enumClass);
        if (!verdict.missingSchemaValues().isEmpty()) {
            return;
        }
        for (String constant : verdict.unboundConstants()) {
            String member = enumClass.name() + "#" + constant;
            findings.add(new PropertyFinding(coordinate, new Finding(BindingCode.UNBOUND_ENUM_CONSTANT.getCode(), member,
                    "the enum constant " + member + " has no value in the schema enum " + name.getName(), null, null, null,
                    "add the value to the schema or remove the constant, or annotate the constant with @GraphQLIgnore"), null));
        }
    }

    /**
     * @param typeName   the name of an object type
     * @param simpleName the simple name of a class
     * @param declared   the name that {@code @GraphQLType} declares on the class, or empty
     * @param convention the naming convention of the type classes, or {@code null} for none
     * @return whether the class matches the object type by its declared name, the convention or its simple name
     */
    public static boolean matchesClass(String typeName, String simpleName, String declared, @Nullable String convention) {
        if (!declared.isEmpty()) {
            return declared.equals(typeName);
        }
        return !TypeClassDerivation.matching(typeName, convention, List.of(
                new TypeClassDerivation.Candidate(simpleName, simpleName, ""))).isEmpty() || simpleName.equals(typeName);
    }

    @Nullable
    private static SchemaLocation location(SchemaModel schema, String coordinate) {
        SourceLocation at = schema.locationOf(coordinate).orElse(null);
        if (at != null && at.getLine() > 0) {
            return new SchemaLocation(at.getSourceName() == null ? "schema" : at.getSourceName(), at.getLine(), at.getColumn());
        }
        return null;
    }

    // The rule for a Kotlin class that serves a field of an object type through a property it inherits from Kotlin interfaces. The
    // annotation of an interface getter does not reliably reach the property of an implementing class (kapt inherits it, KSP does not,
    // and the generator leaves out an annotated repeat of a property in a plain interface), so the class has to declare the guard on its
    // own property. The compile-time check and the startup call this one function with the same facts, so they reach one verdict.
    //
    // <p>The guard is required when (A) an {@code @Introspected} interface above the class declares the property with a
    // non-excluded annotation, or (B) a schema interface repeats the field that it inherits from another schema interface and adds or
    // changes a directive on it. The class passes when its own declaration of the property carries every annotation type of (A) and,
    // for (B), at least one non-excluded annotation. Only the annotation type is compared, never its value.</p>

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
    public static Finding handWrittenGuard(TypeDefinitionRegistry schema, String typeName, String fieldName, String className,
                                List<InterfaceProperty> interfaces, Set<String> own) {
        Set<String> required = new TreeSet<>();
        List<String> carriers = new ArrayList<>();
        for (InterfaceProperty it : interfaces) {
            List<String> guards = it.annotations().stream().filter(TypeClassDerivation::isGuardCandidate).toList();
            if (!guards.isEmpty()) {
                required.addAll(guards);
                carriers.add(it.interfaceName());
            }
        }
        Added added = added(schema, typeName, fieldName);
        if (required.isEmpty() && added == null) {
            return null;
        }
        Set<String> declared = new TreeSet<>(own.stream().filter(TypeClassDerivation::isGuardCandidate).toList());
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
                .map(TypeClassDerivation::print).sorted().toList();
    }

    // the order of the arguments of a directive is not part of its meaning, so two uses that differ only in it print alike
    private static String print(Directive directive) {
        List<Argument> arguments = directive.getArguments().stream().sorted(Comparator.comparing(Argument::getName)).toList();
        return AstPrinter.printAstCompact(directive.transform(builder -> builder.arguments(arguments)));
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

    /**
     * One class that can stand for an object type.
     *
     * @param className     the binary name of the class
     * @param simpleName    its simple name
     * @param declaredName  the value of {@code @GraphQLType(name)}, or an empty string
     */
    public record Candidate(String className, String simpleName, String declaredName) {
    }

    /**
     * One Kotlin interface above the class.
     *
     * @param interfaceName the binary name of the interface
     * @param annotations   the names of the annotation types that the property carries where the interface declares it
     */
    public record InterfaceProperty(String interfaceName, Set<String> annotations) {
    }

    private record Added(String interfaceName, List<String> directives) {
    }

    /**
     * @param field      the coordinate of the field that the property or the method of the class serves
     * @param finding    what the startup finds in the property or the method, if the startup binds the class that the finding came
     *                   from: a visitor reports it as a warning, because the class is matched to the object type by its name and
     *                   the startup can replace the property or bind another class
     * @param inputClass the binary name of the input class of an {@code unmapped-input-property} finding, whose report depends on
     *                   the other uses of the class, or {@code null} for any other finding
     */
    public record PropertyFinding(String field, Finding finding, @Nullable String inputClass) {
    }

    /**
     * @param findings  the findings of the properties and the methods of the class
     * @param inputUses the input classes and input types that the arguments of the methods reach, with whether each bound
     *                  completely: the startup reports an unmapped property of an input class by every use of the class
     */
    public record TypeClassFindings(List<PropertyFinding> findings, List<InputBindingFindings.InputUse> inputUses) {
    }
}

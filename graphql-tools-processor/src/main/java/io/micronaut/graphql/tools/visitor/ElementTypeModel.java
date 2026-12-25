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
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.naming.NameUtils;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationView;
import io.micronaut.graphql.tools.binding.internal.model.JClass;
import io.micronaut.graphql.tools.binding.internal.model.JEnumConstant;
import io.micronaut.graphql.tools.binding.internal.model.JMethod;
import io.micronaut.graphql.tools.binding.internal.model.JParameter;
import io.micronaut.graphql.tools.binding.internal.model.JProperty;
import io.micronaut.graphql.tools.binding.internal.model.Nullability;
import io.micronaut.graphql.tools.binding.internal.model.ResolverMarkers;
import io.micronaut.graphql.tools.binding.internal.model.TypeModel;
import io.micronaut.graphql.tools.binding.internal.model.TypeRef;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.ElementQuery;
import io.micronaut.inject.ast.EnumElement;
import io.micronaut.inject.ast.GenericPlaceholderElement;
import io.micronaut.inject.ast.MethodElement;
import io.micronaut.inject.ast.ParameterElement;
import io.micronaut.inject.ast.PropertyElement;
import io.micronaut.inject.ast.PropertyElementQuery;
import io.micronaut.inject.ast.WildcardElement;
import io.micronaut.inject.visitor.VisitorContext;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The compile-time adapter of the type model: it reads {@link ClassElement} and {@link MethodElement}, and the annotation
 * metadata that the Micronaut visitor context builds for them. It looks only at types that the visited class reaches, its
 * supertypes and the member, parameter and return types of what it reads; it never looks a class up by name, so the
 * decision about a class depends on nothing that Gradle does not associate with it. The one exception is the lookup that the
 * client visitor passes, for the subtypes that {@code @JsonSubTypes} on a result type names: the class file of the result type refers
 * to them. An instance belongs to one visitor start and caches per instance.
 */
final class ElementTypeModel implements TypeModel {

    private static final Pattern SYNTHETIC_NAME = Pattern.compile("arg\\d+");

    private static final String INTRODUCTION = "io.micronaut.aop.Introduction";
    private static final String INTROSPECTED = "io.micronaut.core.annotation.Introspected";
    private static final String KOTLIN_ELEMENTS = "io.micronaut.kotlin.processing.";
    private static final String JAVAC_ELEMENTS = "io.micronaut.annotation.processing.";
    private static final String SERDE_CONFIG = "io.micronaut.serde.config.annotation.SerdeConfig";
    private static final String SERDE_NAMING = "io.micronaut.serde.config.naming.";
    private static final String MODELS = "io.micronaut.graphql.tools.annotation.GraphQLModels";

    // what makes a class a bean by its own declaration, as the startup's bean set sees it
    private static final Set<String> BEAN_DEFINING = Set.of("jakarta.inject.Singleton", "jakarta.inject.Scope",
            "io.micronaut.context.annotation.Bean", "io.micronaut.context.annotation.Prototype",
            "io.micronaut.context.annotation.Context", "io.micronaut.context.annotation.Infrastructure",
            "io.micronaut.runtime.context.scope.Refreshable", "io.micronaut.runtime.context.scope.ThreadLocal",
            "io.micronaut.runtime.http.scope.RequestScope");

    // the Object methods that are never resolver methods, by signature as the startup lists them
    private static final Set<String> OBJECT_SIGNATURES = Set.of("equals(java.lang.Object)", "hashCode()", "toString()",
            "getClass()", "notify()", "notifyAll()", "wait()", "wait(long)", "wait(long,int)");

    // the members of GroovyObject, which a Groovy class has and the startup never binds
    private static final Set<String> GROOVY_OBJECT = Set.of("getMetaClass", "setMetaClass", "getProperty", "setProperty",
            "invokeMethod");

    private final ModelCoverage coverage;
    private final Map<String, ClassElement> reachable = new HashMap<>();
    private final Map<String, ElementClass> classes = new HashMap<>();
    private final Map<TypeRef, ElementClass> parameterized = new HashMap<>();
    private final Map<TypeRef, ResultTypeCursor> resultCursors = new IdentityHashMap<>();
    private final Map<TypeRef, ElementClass> resultClasses = new IdentityHashMap<>();
    private final Map<String, MethodElement> methods = new HashMap<>();
    @Nullable
    private ResultTypeCursor activeResultCursor;

    // looks a class up by name, for a class that an annotation names and no type of the visited class reaches (a subtype in
    // @JsonSubTypes); null for the resolver visitor, which never does
    @Nullable
    private final Function<String, ClassElement> lookup;

    ElementTypeModel(ModelCoverage coverage) {
        this(coverage, null);
    }

    ElementTypeModel(ModelCoverage coverage, @Nullable Function<String, ClassElement> lookup) {
        this.coverage = coverage;
        this.lookup = lookup;
    }

    /**
     * @param method a method of a class that was read here
     * @return the method as the rules see it
     */
    JMethod method(MethodElement method) {
        return new ElementMethod(method);
    }

    // the client return type keeps its KSP use-site cursor only until this operation's result rules finish
    TypeRef clientResultReturnType(VisitorContext context, ClassElement client, MethodElement method) {
        clearClientResultTypes();
        TypeRef declared = ref(method.getGenericReturnType(), method.getMethodAnnotationMetadata(),
                !method.isSuspend() && kotlinStub(method.getDeclaringType()));
        ResultTypeCursor cursor = isKsp(client) ? KspResultTypes.methodReturnType(context, client, method) : null;
        activeResultCursor = cursor;
        return resultType(declared, cursor);
    }

    // do not retain KSType instances after this operation
    void clearClientResultTypes() {
        resultCursors.clear();
        resultClasses.clear();
        activeResultCursor = null;
    }

    /**
     * @param element a class element that the visitor was given
     * @return the class as the rules see it
     */
    ElementClass of(ClassElement element) {
        reachable.put(element.getName(), element);
        return classes.computeIfAbsent(element.getName(), it -> new ElementClass(element, element));
    }

    /**
     * @param parameter a parameter of a method of a class that was read here
     * @return the parameter as the rules see it
     */
    JParameter parameter(ParameterElement parameter) {
        return new ElementParameter(parameter);
    }

    /**
     * @param signature a method signature as {@link JMethod#signature()} prints it
     * @return the element of a method that this model handed out, or {@code null}
     */
    @Nullable
    MethodElement elementOf(String signature) {
        return methods.get(signature);
    }

    @Override
    public JClass resolve(TypeRef ref) {
        ClassElement element = reachable.get(ref.rawName());
        if (element == null && lookup != null) {
            element = lookup.apply(ref.rawName());
            if (element != null) {
                reachable.put(ref.rawName(), element);
            }
        }
        if (element == null) {
            throw new IllegalArgumentException(ref.rawName() + " is not reachable from a class that was resolved here.");
        }
        return of(element);
    }

    @Override
    public JClass resolveParameterized(TypeRef ref) {
        ElementClass specialized = parameterized.get(ref);
        return specialized == null ? resolve(ref) : specialized;
    }

    @Override
    public JClass resolveClientResult(TypeRef ref) {
        ElementClass resolved = resultClasses.get(ref);
        if (resolved == null) {
            resolved = (ElementClass) resolveParameterized(ref);
        }
        ResultTypeCursor cursor = resultCursors.get(ref);
        if (cursor == null && activeResultCursor != null) {
            cursor = KspResultTypes.classType(resolved.element, activeResultCursor);
        }
        return cursor == null ? resolved : new ElementClass(resolved.element, resolved.erasure, cursor);
    }

    private TypeRef resultType(TypeRef declared, @Nullable ResultTypeCursor cursor) {
        if (cursor == null) {
            return declared;
        }
        TypeRef component = declared.componentType() == null ? null : resultType(declared.componentType(), cursor.component());
        List<TypeRef> arguments = new ArrayList<>();
        if (component != null) {
            arguments.addAll(component.typeArguments());
        } else {
            for (int i = 0; i < declared.typeArguments().size(); i++) {
                arguments.add(resultType(declared.typeArguments().get(i), cursor.argument(i)));
            }
        }
        Nullability nullability = cursor.nullability() == Nullability.UNKNOWN ? declared.nullability() : cursor.nullability();
        boolean kotlin = declared.kotlin() || cursor.nullability() != Nullability.UNKNOWN;
        TypeRef resolved = new TypeRef(declared.rawName(), arguments, nullability, declared.primitive(), kotlin, component);
        resultCursors.put(resolved, cursor);
        ElementClass specialized = parameterized.get(declared);
        if (specialized != null) {
            resultClasses.put(resolved, specialized);
        }
        return resolved;
    }

    /**
     * @param element a class
     * @return whether it is a concrete class, which a factory method can expose as a bean without a scope annotation of its own
     */
    static boolean isConcreteClass(ClassElement element) {
        return !element.isInterface() && !element.isAbstract() && !element.isEnum();
    }

    /**
     * @param method a method of a {@code @Factory} class
     * @return whether the method defines a bean: it carries a bean-defining annotation of its own
     */
    static boolean isBeanFactoryMethod(MethodElement method) {
        return !method.isPrivate() && !method.isStatic() && BEAN_DEFINING.stream().anyMatch(method::hasDeclaredStereotype);
    }

    /**
     * @param element a resolver class, or an introduction interface that is a resolver bean
     * @return whether the class is one the visitor checks: a concrete class that is a bean, or an introduction advice
     * interface with a scope annotation of its own, whose methods are all abstract and whose generated bean is concrete. A concrete class is a bean when a
     * bean-defining annotation is declared on it. The resolver annotations and the marker interfaces carry no bean
     * stereotype, so a class that only carries one, or inherits one, is not one the startup ever sees.
     */
    static boolean isBeanClass(ClassElement element) {
        if (element.isInterface()) {
            return element.hasStereotype(INTRODUCTION) && BEAN_DEFINING.stream().anyMatch(element::hasDeclaredStereotype);
        }
        if (element.isAbstract() || element.isEnum() || element.isRecord()) {
            return false;
        }
        if (BEAN_DEFINING.stream().anyMatch(element::hasDeclaredStereotype)) {
            return true;
        }
        return false;
    }

    private TypeRef ref(ClassElement type, AnnotationMetadata declaration) {
        return ref(type, declaration, false, Set.of());
    }

    // stub: the declaration is a member of a Kotlin class that kapt wrote as a Java stub, whose nullability annotations are read
    private TypeRef ref(ClassElement type, AnnotationMetadata declaration, boolean stub) {
        return ref(type, declaration, stub, Set.of());
    }

    private TypeRef ref(ClassElement type, AnnotationMetadata declaration, boolean stub, Set<String> variables) {
        if (type.isArray()) {
            TypeRef component = argument(type.fromArray(), variables);
            String name = component.array() ? arrayName(component.rawName(), component.primitive()) : component.rawName();
            boolean kotlin = isKsp(type);
            // KSP exposes component nullability through ClassElement.fromArray(), so the array container stays unknown.
            Nullability nullability = kotlin ? Nullability.UNKNOWN : declared(declaration);
            return new TypeRef(name, component.typeArguments(), nullability, component.primitive() && !component.array(), kotlin, component);
        }
        ClassElement raw = resolved(type);
        if (raw.isArray()) {
            return ref(raw, declaration, stub, variables);
        }
        ClassElement erasure = erased(raw);
        reachable.put(raw.getName(), erasure);
        Set<String> open = raw instanceof GenericPlaceholderElement placeholder
                ? with(variables, placeholder.getVariableName()) : variables;
        List<TypeRef> arguments = new ArrayList<>();
        for (ClassElement argument : raw.getBoundGenericTypes()) {
            arguments.add(argument(argument, open));
        }
        boolean kotlin = isKsp(type);
        // under kapt, the annotation that Kotlin wrote into the stub is the nullability of the Kotlin type; a stub holds none for a
        // type argument, a type variable or an array, and a primitive is never compared, as under KSP
        boolean stubbed = stub && !kotlin && usable(type) && !type.isPrimitive();
        Nullability nullability = kotlin ? type.isNullable() ? Nullability.NULLABLE : Nullability.NON_NULL : declared(declaration);
        TypeRef ref = new TypeRef(raw.getName(), arguments, nullability, raw.isPrimitive(), false,
                kotlin || stubbed && nullability != Nullability.UNKNOWN);
        if (lookup != null && !arguments.isEmpty() && !(raw instanceof GenericPlaceholderElement || raw instanceof WildcardElement)) {
            parameterized.computeIfAbsent(ref, ignored -> new ElementClass(raw, erasure));
        }
        return ref;
    }

    /**
     * @param type a class element
     * @return whether the class is written in Kotlin: a KSP element whose declaration is not Java (KSP reads the Java classes of a
     * mixed module with the same element type), or a kapt stub that carries the Kotlin metadata
     */
    static boolean isKotlin(ClassElement type) {
        return isKsp(type) && !KspElements.isJavaDeclaration(type) || kotlinStub(type);
    }

    // only the KSP elements carry the nullability of a Kotlin type; under kapt a Kotlin class is read as Java stubs
    static boolean isKsp(ClassElement type) {
        return type.getClass().getName().startsWith(KOTLIN_ELEMENTS);
    }

    // the nullability that an annotation of the declaration states; Micronaut maps the annotations of JetBrains that kapt writes
    // to the jakarta ones
    private static Nullability declared(AnnotationMetadata declaration) {
        return declaration.hasStereotype("javax.annotation.Nullable")
                || declaration.hasStereotype("jakarta.annotation.Nullable")
                || declaration.hasStereotype("io.micronaut.core.annotation.Nullable")
                ? Nullability.NULLABLE
                : declaration.hasStereotype("io.micronaut.core.annotation.NonNull")
                || declaration.hasStereotype("jakarta.annotation.Nonnull")
                ? Nullability.NON_NULL : Nullability.UNKNOWN;
    }

    // kapt writes the annotation on the member of a stub for every reference type of the declaration, but none inside a type
    // argument; a type variable and an array carry none that the rules can trust
    private static boolean usable(ClassElement type) {
        return !(type instanceof GenericPlaceholderElement) && !type.isArray();
    }

    // the declaring class of a stub is a Kotlin class when it carries the Kotlin metadata annotation, which Micronaut's annotation
    // metadata leaves out, so the compiler's own element is asked; the elements of KSP and Groovy are not javac elements
    private static boolean kotlinStub(ClassElement declaring) {
        return declaring.getClass().getName().startsWith(JAVAC_ELEMENTS) && JavacElements.carriesKotlinMetadata(declaring);
    }

    // a wildcard or a type variable is read as its first bound, as the runtime reads the type argument; a variable that is
    // bound by itself (T extends Comparable<T>) is followed once and read as its bound without arguments the second time
    private TypeRef argument(ClassElement argument, Set<String> variables) {
        if (argument.isArray()) {
            return ref(argument, AnnotationMetadata.EMPTY_METADATA, false, variables);
        }
        if (argument instanceof WildcardElement wildcard) {
            List<? extends ClassElement> bounds = wildcard.getUpperBounds();
            return bounds.isEmpty() ? ref(argument, AnnotationMetadata.EMPTY_METADATA, false, variables)
                    : argument(bounds.get(0), variables);
        }
        if (argument instanceof GenericPlaceholderElement placeholder) {
            if (placeholder.getResolved().isPresent()) {
                ClassElement resolved = placeholder.getResolved().get();
                while (resolved.isArray()) {
                    resolved = resolved.fromArray();
                }
                return argument(resolved, variables);
            }
            List<? extends ClassElement> bounds = placeholder.getBounds();
            if (bounds.isEmpty()) {
                return ref(argument, AnnotationMetadata.EMPTY_METADATA, false, variables);
            }
            if (variables.contains(placeholder.getVariableName())) {
                ClassElement bound = bounds.get(0);
                reachable.put(bound.getName(), erased(bound));
                return new TypeRef(bound.getName(), List.of(), Nullability.UNKNOWN, bound.isPrimitive(), false);
            }
            return argument(bounds.get(0), with(variables, placeholder.getVariableName()));
        }
        return ref(argument, AnnotationMetadata.EMPTY_METADATA, false, variables);
    }

    // a type variable that a subclass binds (Base<T> extended as Base<CompletionStage<String>>) is the type it is bound to
    private static ClassElement resolved(ClassElement type) {
        return type instanceof GenericPlaceholderElement placeholder ? placeholder.getResolved().orElse(type) : type;
    }

    // what the rules ask of a reached type is its erasure: Micronaut resolves the type arguments of a type variable that is
    // bound by itself (T extends Comparable<T>) without end when it is asked whether such a type is assignable
    private static ClassElement erased(ClassElement element) {
        ClassElement current = element;
        for (int i = 0; i < 16; i++) {
            if (current instanceof GenericPlaceholderElement placeholder && !placeholder.getBounds().isEmpty()) {
                current = placeholder.getBounds().get(0);
            } else if (current instanceof WildcardElement wildcard && !wildcard.getUpperBounds().isEmpty()) {
                current = wildcard.getUpperBounds().get(0);
            } else {
                break;
            }
        }
        // a primitive and a type without arguments are their own erasure
        return current.isPrimitive() || current.getBoundGenericTypes().isEmpty() ? current : current.getRawClassElement();
    }

    private static Set<String> with(Set<String> variables, String name) {
        Set<String> result = new LinkedHashSet<>(variables);
        result.add(name);
        return result;
    }

    private static AnnotationView view(@Nullable AnnotationMetadata metadata) {
        return view(metadata, false);
    }

    private static AnnotationView view(@Nullable AnnotationMetadata metadata, boolean declared) {
        return metadata == null || metadata == AnnotationMetadata.EMPTY_METADATA
                ? AnnotationView.none() : new MetadataView(metadata, declared);
    }

    // the method as the startup prints it in a message, for example a.b.C#m(java.lang.String,int)
    static String signature(MethodElement method) {
        return method.getDeclaringType().getName() + "#" + method.getName()
                + Arrays.stream(method.getParameters()).map(it -> typeName(it.getType()))
                .collect(Collectors.joining(",", "(", ")"));
    }

    // the name that Class#getName gives, which the startup prints in a method signature
    private static String typeName(ClassElement type) {
        if (!type.isArray()) {
            return type.getName();
        }
        ClassElement component = type.fromArray();
        return arrayName(typeName(component), component.isPrimitive());
    }

    private static String arrayName(String name, boolean primitive) {
        if (name.startsWith("[")) {
            return "[" + name;
        }
        if (primitive) {
            return "[" + switch (name) {
                case "boolean" -> "Z";
                case "byte" -> "B";
                case "char" -> "C";
                case "double" -> "D";
                case "float" -> "F";
                case "int" -> "I";
                case "long" -> "J";
                default -> "S";
            };
        }
        return "[L" + name + ";";
    }

    private static Optional<String> serdeProperty(PropertyElement property, AnnotationMetadata metadata, ClassElement beanType) {
        if (metadata.stringValue("com.fasterxml.jackson.annotation.JsonProperty", "value")
                .filter(it -> !it.isEmpty()).isPresent()) {
            return Optional.empty();
        }
        Optional<String> propertyNaming = metadata.stringValue(SERDE_CONFIG, "naming")
                .filter(it -> !it.isEmpty())
                .filter(it -> !it.equals(SERDE_NAMING + "IdentityStrategy"));
        if (propertyNaming.isPresent()) {
            return translated(property, propertyNaming.get());
        }
        return beanType.getAnnotationMetadata().stringValue(SERDE_CONFIG, "naming")
                .filter(it -> !it.isEmpty())
                .flatMap(it -> translated(property, it));
    }

    private static Optional<String> translated(PropertyElement property, String naming) {
        // Serde's processor resolves custom strategies into SerdeConfig.property metadata; only built-ins are applied here.
        // The annotations are read by name: the serde API is not on every classpath the processor runs on.
        String name = property.getName();
        String result = switch (naming) {
            case SERDE_NAMING + "SnakeCaseStrategy" -> NameUtils.underscoreSeparate(name).toLowerCase(java.util.Locale.ROOT);
            case SERDE_NAMING + "KebabCaseStrategy" -> NameUtils.hyphenate(name);
            case SERDE_NAMING + "UpperCamelCaseStrategy" -> NameUtils.capitalize(name);
            case SERDE_NAMING + "LowerCamelCaseStrategy" -> NameUtils.decapitalize(name);
            case SERDE_NAMING + "LowerCaseStrategy" -> name.toLowerCase(java.util.Locale.ROOT);
            default -> "";
        };
        return result.isEmpty() ? Optional.empty() : Optional.of(result);
    }

    private record MetadataView(AnnotationMetadata metadata, boolean declared, @Nullable String serdeProperty) implements AnnotationView {

        MetadataView(AnnotationMetadata metadata, boolean declared) {
            this(metadata, declared, null);
        }

        private Optional<? extends AnnotationValue<?>> annotation(String name) {
            return declared ? metadata.findDeclaredAnnotation(name) : metadata.findAnnotation(name);
        }

        @Override
        public boolean has(String annotation) {
            return declared ? annotation(annotation).isPresent() : metadata.hasStereotype(annotation);
        }

        @Override
        public Optional<String> stringValue(String annotation, String member) {
            if (SERDE_CONFIG.equals(annotation) && "property".equals(member) && serdeProperty != null) {
                return Optional.of(serdeProperty);
            }
            return declared ? annotation(annotation).flatMap(value -> value.stringValue(member)) : metadata.stringValue(annotation, member);
        }

        @Override
        public List<String> stringValues(String annotation, String member) {
            return annotation(annotation).map(value -> List.of(value.stringValues(member))).orElse(List.of());
        }

        @Override
        public List<String> classValues(String annotation, String member) {
            List<String> names = new ArrayList<>();
            annotation(annotation).ifPresent(value -> {
                for (AnnotationClassValue<?> classValue : value.annotationClassValues(member)) {
                    names.add(classValue.getName());
                }
            });
            return names;
        }

        @Override
        public List<NamedClass> namedClasses(String annotation, String member, String classMember, String nameMember) {
            List<NamedClass> result = new ArrayList<>();
            annotation(annotation).ifPresent(value -> {
                for (AnnotationValue<Annotation> nested : value.getAnnotations(member)) {
                    nested.annotationClassValue(classMember).ifPresent(it -> {
                        List<String> names = new ArrayList<>();
                        nested.stringValue(nameMember).filter(name -> !name.isEmpty()).ifPresent(names::add);
                        for (String name : nested.stringValues("names")) {
                            if (!name.isEmpty()) {
                                names.add(name);
                            }
                        }
                        if (names.isEmpty()) {
                            result.add(new NamedClass(it.getName(), ""));
                        } else {
                            names.forEach(name -> result.add(new NamedClass(it.getName(), name)));
                        }
                    });
                }
            });
            return result;
        }
    }

    final class ElementClass implements JClass {

        private final ClassElement element;
        private final ClassElement erasure;
        @Nullable
        private final ResultTypeCursor resultCursor;
        @Nullable
        private List<JMethod> bindable;
        @Nullable
        private ResolverMarkers markers;
        @Nullable
        private List<PropertyElement> beanProperties;

        ElementClass(ClassElement element, ClassElement erasure) {
            this(element, erasure, null);
        }

        ElementClass(ClassElement element, ClassElement erasure, @Nullable ResultTypeCursor resultCursor) {
            this.element = element;
            this.erasure = erasure;
            this.resultCursor = resultCursor;
        }

        ClassElement element() {
            return element;
        }

        @Override
        public String name() {
            return element.getName();
        }

        @Override
        public Kind kind() {
            if (element.isInterface()) {
                return Kind.INTERFACE;
            }
            if (element.isEnum()) {
                return Kind.ENUM;
            }
            if (element.isRecord()) {
                return Kind.RECORD;
            }
            return element.isAbstract() ? Kind.ABSTRACT_CLASS : Kind.CLASS;
        }

        @Override
        public AnnotationView annotations() {
            return view(element.getAnnotationMetadata());
        }

        @Override
        public AnnotationView declaredAnnotations() {
            return view(element.getAnnotationMetadata(), true);
        }

        @Override
        public ResolverMarkers markers() {
            if (markers == null) {
                markers = MarkerAnalysis.of(element);
            }
            return markers;
        }

        @Override
        public List<JMethod> bindableMethods() {
            if (bindable == null) {
                List<JMethod> result = new ArrayList<>();
                ResolverMarkers fixed = markers();
                for (MethodElement method : element.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance())) {
                    if (isBindable(method) && fixed.admits(method.getName(), MarkerAnalysis.arity(method))) {
                        ElementMethod adapted = new ElementMethod(method);
                        methods.put(adapted.signature(), method);
                        result.add(adapted);
                    }
                }
                bindable = result;
            }
            return bindable;
        }

        private boolean isBindable(MethodElement method) {
            // the startup binds the executable methods of the bean, which are the non-private ones
            if (method.isPrivate() || method.isStatic() || method.isSynthetic()) {
                return false;
            }
            String name = method.getName();
            // the members that the Groovy compiler adds, which the startup never binds; a Java method may start with $
            if ((name.startsWith("$") || GROOVY_OBJECT.contains(name)) && element.isAssignable("groovy.lang.GroovyObject")) {
                return false;
            }
            if (method.getDeclaringType().getName().equals("java.lang.Object")) {
                return false;
            }
            String signature = name + Arrays.stream(method.getParameters()).map(it -> typeName(it.getType()))
                    .collect(Collectors.joining(",", "(", ")"));
            return !OBJECT_SIGNATURES.contains(signature);
        }

        // the properties as the introspection visitor of Micronaut reads them, which is what the startup finds in the
        // introspection: the same query, the properties that are not excluded, and the parameters of the primary constructor
        private List<PropertyElement> beanProperties() {
            if (beanProperties == null) {
                beanProperties = element.getBeanProperties(PropertyElementQuery.of(element)
                                .ignoreSettersWithDifferingType(true)).stream()
                        .filter(it -> !it.isExcluded())
                        .toList();
            }
            return beanProperties;
        }

        @Override
        public List<JProperty> readableProperties() {
            return beanProperties().stream().filter(it -> !it.isWriteOnly())
                    .<JProperty>map(it -> new ElementProperty(it, element, resultCursor)).toList();
        }

        @Override
        public List<JProperty> writableProperties() {
            // the parameters of the primary constructor and of the static creator: the introspection sets a property from either
            Set<String> constructorArguments = Stream.of(element.getPrimaryConstructor(), element.findStaticCreator())
                    .flatMap(Optional::stream)
                    .flatMap(it -> Arrays.stream(it.getParameters()))
                    .map(ParameterElement::getName)
                    .collect(Collectors.toSet());
            return beanProperties().stream()
                    .filter(it -> !it.isReadOnly() || constructorArguments.contains(it.getName()))
                    .<JProperty>map(it -> new ElementProperty(it, element, resultCursor))
                    .toList();
        }

        // a class has an introspection when it is annotated with @Introspected or an annotation that carries it, or a
        // @GraphQLModels of this compilation lists it; the classes that @Introspected(classes) on another class lists are
        // not visible from this one
        @Override
        public boolean introspected() {
            // @GraphQLModels carries @Introspected for the classes it lists, not for the class it is declared on
            boolean own = element.hasStereotype(INTROSPECTED) && (!element.hasDeclaredAnnotation(MODELS)
                    || element.hasDeclaredAnnotation(INTROSPECTED) || element.getAnnotationNamesByStereotype(INTROSPECTED)
                    .stream().anyMatch(it -> !it.equals(MODELS)));
            return own || coverage.covers(element.getName(), element.getAnnotationNames(),
                    element.isPublic());
        }

        @Override
        public List<JEnumConstant> enumConstants() {
            if (!(element instanceof EnumElement enumElement)) {
                return List.of();
            }
            boolean ksp = isKsp(element);
            return enumElement.elements().stream()
                    .filter(it -> !ksp || KspElements.isEnumEntry(it))
                    .map(it -> enumConstant(it.getName(), view(it.getAnnotationMetadata())))
                    .toList();
        }

        private static JEnumConstant enumConstant(String name, AnnotationView annotations) {
            String declared = annotations.stringValue(AnnotationNames.FIELD, "value").filter(it -> !it.isEmpty()).orElse(name);
            return new JEnumConstant(declared, annotations);
        }

        @Override
        public boolean isAssignableTo(String binaryName) {
            return element.getName().equals(binaryName) || erasure.isAssignable(binaryName)
                    || binaryName.indexOf('$') >= 0 && erasure.isAssignable(binaryName.replace('$', '.'));
        }

        @Override
        public List<TypeRef> typeArgumentsOf(String supertypeBinaryName) {
            List<TypeRef> arguments = element.getTypeArguments(supertypeBinaryName).values().stream()
                    .map(it -> argument(it, Set.of()))
                    .toList();
            if (resultCursor == null || !"java.lang.Iterable".equals(supertypeBinaryName) || arguments.isEmpty()) {
                return arguments;
            }
            ResultTypeCursor elementCursor = resultCursor.iterableElement();
            if (elementCursor == null) {
                return arguments;
            }
            List<TypeRef> resolved = new ArrayList<>(arguments);
            resolved.set(0, resultType(resolved.get(0), elementCursor));
            return resolved;
        }

        @Override
        public List<JClass> supertypesAnnotatedWith(String annotation) {
            List<JClass> result = new ArrayList<>();
            Set<String> visited = new LinkedHashSet<>();
            collect(element, annotation, visited, result);
            return result;
        }

        private void collect(ClassElement type, String annotation, Set<String> visited, List<JClass> result) {
            List<ClassElement> parents = new ArrayList<>();
            type.getSuperType().ifPresent(parents::add);
            parents.addAll(type.getInterfaces());
            for (ClassElement parent : parents) {
                if (!visited.add(parent.getName()) || parent.getName().equals("java.lang.Object")) {
                    continue;
                }
                if (parent.hasDeclaredAnnotation(annotation)) {
                    result.add(of(parent));
                }
                collect(parent, annotation, visited, result);
            }
        }
    }

    private final class ElementMethod implements JMethod {

        private final MethodElement method;
        private final String signature;

        ElementMethod(MethodElement method) {
            this.method = method;
            this.signature = ElementTypeModel.signature(method);
        }

        @Override
        public String name() {
            return method.getName();
        }

        @Override
        public JClass declaringType() {
            return of(method.getDeclaringType());
        }

        @Override
        public List<JParameter> parameters() {
            return Arrays.stream(method.getParameters()).<JParameter>map(ElementParameter::new).toList();
        }

        @Override
        public TypeRef genericReturnType() {
            return ref(method.getGenericReturnType(), method.getMethodAnnotationMetadata(),
                    !method.isSuspend() && kotlinStub(method.getDeclaringType()));
        }

        @Override
        public boolean suspend() {
            return method.isSuspend();
        }

        @Override
        public AnnotationView annotations() {
            return view(method.getAnnotationMetadata());
        }

        @Override
        public String signature() {
            return signature;
        }
    }

    private final class ElementParameter implements JParameter {

        private final ParameterElement parameter;

        ElementParameter(ParameterElement parameter) {
            this.parameter = parameter;
        }

        @Override
        public String name() {
            return parameter.getName();
        }

        @Override
        public boolean nameIsSynthetic() {
            return SYNTHETIC_NAME.matcher(parameter.getName()).matches();
        }

        @Override
        public TypeRef type() {
            return ref(parameter.getGenericType(), parameter.getAnnotationMetadata(),
                    kotlinStub(parameter.getMethodElement().getDeclaringType()));
        }

        @Override
        public AnnotationView annotations() {
            return view(parameter.getAnnotationMetadata());
        }
    }

    private final class ElementProperty implements JProperty {

        private final PropertyElement property;
        private final ClassElement beanType;
        @Nullable
        private final ResultTypeCursor resultCursor;

        ElementProperty(PropertyElement property, ClassElement beanType, @Nullable ResultTypeCursor resultCursor) {
            this.property = property;
            this.beanType = beanType;
            this.resultCursor = resultCursor;
        }

        @Override
        public String name() {
            return property.getName();
        }

        @Override
        public TypeRef type() {
            TypeRef declared = ref(property.getGenericType(), property.getAnnotationMetadata(), kotlinStub(property.getDeclaringType()));
            return resultCursor == null ? declared : resultType(declared, resultCursor.property(property));
        }

        @Override
        public AnnotationView annotations() {
            AnnotationMetadata metadata = property.getAnnotationMetadata();
            Optional<String> name = metadata.stringValue(SERDE_CONFIG, "property")
                    .filter(it -> !it.isEmpty())
                    .or(() -> serdeProperty(property, metadata, beanType));
            return new MetadataView(metadata, false, name.orElse(null));
        }

        @Override
        public String accessorText() {
            return "get" + Character.toUpperCase(property.getName().charAt(0)) + property.getName().substring(1) + "()";
        }
    }
}

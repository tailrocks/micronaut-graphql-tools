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

import graphql.language.FieldDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ListType;
import graphql.language.NonNullType;
import graphql.language.ObjectTypeDefinition;
import graphql.language.ScalarTypeDefinition;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.schema.idl.ScalarInfo;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames;
import io.micronaut.graphql.tools.binding.internal.model.JClass;
import io.micronaut.graphql.tools.binding.internal.model.JMethod;
import io.micronaut.graphql.tools.binding.internal.model.JParameter;
import io.micronaut.graphql.tools.binding.internal.model.TypeModel;
import io.micronaut.graphql.tools.binding.internal.model.TypeRef;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.CountMismatch;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.DuplicateParameter;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.InvalidSource;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.ParameterWithoutArgument;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.Slot;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.UnsatisfiableParameter;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.UntypedDataLoader;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.SlotKind;
import io.micronaut.graphql.tools.binding.internal.rules.ClassVerdict.FieldVerdict;
import io.micronaut.graphql.tools.binding.internal.rules.ClassVerdict.MethodVerdict;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaModel;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaTypes;
import io.micronaut.graphql.tools.binding.internal.schema.WrapperRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The rule bodies for one resolver method. Both adapters call them.
 */
@Internal
public final class ResolverClassRules {

    private static final String DATA_FETCHING_ENVIRONMENT = "graphql.schema.DataFetchingEnvironment";
    private static final String DATA_LOADER = "org.dataloader.DataLoader";
    private static final String GRAPHQL_CONTEXT = "graphql.GraphQLContext";
    private static final String SELECTION_SET = "graphql.schema.DataFetchingFieldSelectionSet";
    private static final String LOCALE = "java.util.Locale";
    private static final String PRINCIPAL = "java.security.Principal";
    private static final String AUTHENTICATION = "io.micronaut.security.authentication.Authentication";
    private static final String HTTP_REQUEST = "io.micronaut.http.HttpRequest";
    private static final String HTTP_RESPONSE = "io.micronaut.http.HttpResponse";
    private static final String MUTABLE_HTTP_RESPONSE = "io.micronaut.http.MutableHttpResponse";
    private static final String OBJECT = "java.lang.Object";
    private static final String COMPLETION_STAGE = "java.util.concurrent.CompletionStage";
    private static final String PUBLISHER = "org.reactivestreams.Publisher";
    private static final String FLOW = "kotlinx.coroutines.flow.Flow";
    private static final String DATA_FETCHER_RESULT = "graphql.execution.DataFetcherResult";
    private static final String OPTIONAL = "java.util.Optional";
    private static final String ITERABLE = "java.lang.Iterable";
    private static final String ITERATOR = "java.util.Iterator";
    // the wrappers a return type may not nest, outermost first
    private static final List<String> WRAPPERS = List.of(COMPLETION_STAGE, PUBLISHER, DATA_FETCHER_RESULT, OPTIONAL);
    // graphql-java's DefaultValueUnboxer unwraps these at runtime, like Optional
    private static final Set<String> PRIMITIVE_OPTIONALS =
            Set.of("java.util.OptionalInt", "java.util.OptionalLong", "java.util.OptionalDouble");
    private static final List<String> LIFECYCLE_ANNOTATIONS = List.of(
            "io.micronaut.runtime.event.annotation.EventListener",
            "io.micronaut.scheduling.annotation.Scheduled",
            // Scheduled is repeatable: Micronaut keeps its metadata under the container
            "io.micronaut.scheduling.annotation.Schedules",
            "jakarta.annotation.PreDestroy");

    private ResolverClassRules() {
    }

    /**
     * Matches the parameters of a resolver method with the arguments of the field it binds. The source parameter comes
     * first (type resolver methods only). After it, a parameter of an injectable kind binds by its type or annotation, in
     * any position, and is no argument of the field and is not counted: the {@code DataFetchingEnvironment},
     * {@code GraphQLContext}, {@code DataFetchingFieldSelectionSet}, {@code Locale}, a {@code DataLoader<K, V>}, a
     * {@code Principal} or {@code Authentication}, the HTTP request, the HTTP response, an {@code Optional} of it, and a
     * parameter annotated {@code @GraphQLContextValue}. Every other parameter binds by its name or its
     * {@code @GraphQLArgument} value.
     *
     * @param sourceType      the binary name of the source type, or {@code null} for a root resolver method
     * @param parameters      the parameters of the method, in declaration order
     * @param argumentNames   the names of the arguments of the field, in schema order
     * @return the verdict
     */
    public static ArgumentVerdict arguments(@Nullable String sourceType, List<JParameter> parameters,
                                            List<String> argumentNames) {
        int required = argumentNames.size() + (sourceType == null ? 0 : 1);
        if (required == 0 && parameters.isEmpty()) {
            return new ArgumentVerdict(List.of(), null);
        }

        int first = sourceType == null ? 0 : 1;
        int found = Math.min(first, parameters.size());
        for (int i = first; i < parameters.size(); i++) {
            if (injectable(parameters.get(i)) == null) {
                found++;
            }
        }
        if (found != required) {
            return new ArgumentVerdict(List.of(), new CountMismatch(found > required, found, required));
        }

        List<Slot> slots = new ArrayList<>();
        if (sourceType != null) {
            if (!isType(parameters.get(0).type(), sourceType)) {
                return new ArgumentVerdict(slots, new InvalidSource(0));
            }
            slots.add(new Slot(SlotKind.SOURCE, 0, null));
        }

        List<String> available = List.copyOf(argumentNames);
        Set<String> bound = new HashSet<>();
        for (int i = first; i < parameters.size(); i++) {
            JParameter parameter = parameters.get(i);
            SlotKind kind = injectable(parameter);
            if (kind == SlotKind.DATA_LOADER && untypedDataLoader(parameter.type())) {
                return new ArgumentVerdict(slots, new UntypedDataLoader(i));
            }
            if (kind == SlotKind.CONTEXT_VALUE) {
                String declared = parameter.annotations().stringValue(AnnotationNames.CONTEXT_VALUE, "value")
                        .filter(it -> !it.isEmpty()).orElse(null);
                boolean byType = parameter.annotations().stringValue(AnnotationNames.CONTEXT_VALUE, "byType")
                        .map(Boolean::parseBoolean).orElse(false);
                if (byType) {
                    if (declared != null) {
                        return new ArgumentVerdict(slots, new UnsatisfiableParameter(i, "a key in @GraphQLContextValue "
                                + "cannot be combined with byType = true: drop one of them"));
                    }
                    if (parameter.type().primitive() && !parameter.type().array()) {
                        return new ArgumentVerdict(slots, new UnsatisfiableParameter(i, "a primitive cannot hold a context "
                                + "value that is absent: declare the wrapper type"));
                    }
                    slots.add(new Slot(kind, i, null));
                    continue;
                }
                if (declared == null && parameter.nameIsSynthetic()) {
                    return new ArgumentVerdict(slots, new UnsatisfiableParameter(i, "the class file has no parameter "
                            + "names: compile it with -parameters, or give the name in @GraphQLContextValue(\"<name>\")"));
                }
                if (parameter.type().primitive() && !parameter.type().array()) {
                    return new ArgumentVerdict(slots, new UnsatisfiableParameter(i, "a primitive cannot hold a context "
                            + "value that is absent: declare the wrapper type"));
                }
                slots.add(new Slot(kind, i, declared != null ? declared : parameter.name()));
                continue;
            }
            if (kind != null) {
                slots.add(new Slot(kind, i, null));
                continue;
            }
            String declared = parameter.annotations().stringValue(AnnotationNames.ARGUMENT, "value").orElse(null);
            String name = declared != null ? declared : parameter.name();
            if (!available.contains(name)) {
                return new ArgumentVerdict(slots, new ParameterWithoutArgument(i, name, available,
                        declared == null && parameter.nameIsSynthetic() && name.equals("arg" + i)));
            }
            if (!bound.add(name)) {
                return new ArgumentVerdict(slots, new DuplicateParameter(name));
            }
            slots.add(new Slot(SlotKind.ARGUMENT, i, name));
        }
        return new ArgumentVerdict(slots, null);
    }

    /**
     * @param parameter a parameter after the source
     * @return the injectable kind that its annotation or type selects, or {@code null} for an argument of the field
     */
    @Nullable
    private static SlotKind injectable(JParameter parameter) {
        if (parameter.annotations().has(AnnotationNames.ARGUMENT)) {
            // an explicit @GraphQLArgument makes the parameter an argument of the field, whatever its type
            return null;
        }
        if (parameter.annotations().has(AnnotationNames.CONTEXT_VALUE)) {
            return SlotKind.CONTEXT_VALUE;
        }
        TypeRef type = parameter.type();
        if (type.array()) {
            return null;
        }
        return switch (type.rawName()) {
            case DATA_FETCHING_ENVIRONMENT -> SlotKind.ENVIRONMENT;
            case DATA_LOADER -> SlotKind.DATA_LOADER;
            case GRAPHQL_CONTEXT -> SlotKind.CONTEXT;
            case SELECTION_SET -> SlotKind.SELECTION_SET;
            case LOCALE -> SlotKind.LOCALE;
            case PRINCIPAL, AUTHENTICATION -> SlotKind.PRINCIPAL;
            case HTTP_REQUEST -> SlotKind.REQUEST;
            case HTTP_RESPONSE, MUTABLE_HTTP_RESPONSE -> SlotKind.RESPONSE;
            case OPTIONAL -> type.typeArguments().size() == 1 && isResponse(type.typeArguments().get(0))
                    ? SlotKind.OPTIONAL_RESPONSE : null;
            default -> null;
        };
    }

    private static boolean isResponse(TypeRef type) {
        return isType(type, HTTP_RESPONSE) || isType(type, MUTABLE_HTTP_RESPONSE);
    }

    /**
     * @param methodName      the method name
     * @param objectTypeName  the schema type of the field
     * @param sourceType      the binary name of the source type, or {@code null}
     * @param schemaArguments the arguments of the field
     * @return a signature that fits the field, or {@code null} when the field needs no parameter
     */
    @Nullable
    public static String suggestedMethod(String methodName, String objectTypeName, @Nullable String sourceType,
                                         List<SchemaArgument> schemaArguments) {
        List<String> parameters = new ArrayList<>();
        if (sourceType != null) {
            parameters.add(sourceType + " " + Character.toLowerCase(objectTypeName.charAt(0))
                    + objectTypeName.substring(1));
        }
        schemaArguments.forEach(it -> parameters.add(it.typeName() + " " + it.name()));
        return parameters.isEmpty() ? null : methodName + "(" + String.join(", ", parameters) + ")";
    }

    /**
     * @param method a method of a resolver class
     * @return whether {@code @GraphQLIgnore} excludes the method from binding
     */
    public static boolean isIgnored(JMethod method) {
        return method.annotations().has(AnnotationNames.IGNORE);
    }

    /**
     * @param method a method of a resolver class
     * @return whether the method is a lifecycle callback (an event listener, a scheduled method or a pre-destroy
     * method), which never binds a field
     */
    public static boolean isLifecycle(JMethod method) {
        return isLifecycle(method.annotations()::has);
    }

    /**
     * @param hasAnnotation whether the method has the annotation of the given name
     * @return whether the method is a lifecycle callback, as {@link #isLifecycle(JMethod)} says it, for a method that the
     * compile-time visitor reads from its own model
     */
    public static boolean isLifecycle(Predicate<String> hasAnnotation) {
        return LIFECYCLE_ANNOTATIONS.stream().anyMatch(hasAnnotation);
    }

    /**
     * @param method a method of a resolver class
     * @return the coordinate in {@code @GraphQLSchemaCoordinate}, or an empty string when the method has none
     */
    public static String declaredCoordinate(JMethod method) {
        return method.annotations().stringValue(AnnotationNames.SCHEMA_COORDINATE, "value").orElse("");
    }

    /**
     * Whether a method can bind a field of the schema at all. In a class where some method declares a coordinate, only
     * the methods that do are candidates.
     *
     * @param method   a method of a resolver class
     * @param declared the declared coordinate by method signature for the class, or {@code null} when no method of the
     *                 class declares one
     * @return the answer
     */
    public static boolean isCandidate(JMethod method, @Nullable Map<String, String> declared) {
        return !isIgnored(method) && (declared == null || declared.containsKey(method.signature()));
    }

    /**
     * Method-to-field matching: in a class where methods declare coordinates, a method binds the fields that its
     * coordinate names, whatever its own name is, and no other; in any other class it binds the field of its own name
     * and, with {@code accessorPrefixes}, the field its {@code get} or {@code is} prefix leaves.
     *
     * @param method           a method of a resolver class
     * @param fieldName        the name of the field
     * @param coordinates      the coordinates the field answers to ({@code Type.field}, and the same field of an
     *                         interface that the type implements)
     * @param declared         the declared coordinate by method signature for the class, or {@code null} when no method
     *                         of the class declares one
     * @param accessorPrefixes whether {@code getX} and {@code isX} also bind the field {@code x}
     * @return whether the method binds the field
     */
    public static boolean bindsField(JMethod method, String fieldName, Set<String> coordinates,
                                     @Nullable Map<String, String> declared, boolean accessorPrefixes) {
        if (isIgnored(method)) {
            return false;
        }
        if (declared == null) {
            return FieldNames.ofResolverMethod(method.name(), accessorPrefixes).contains(fieldName);
        }
        String coordinate = declared.get(method.signature());
        return coordinate != null && coordinates.contains(coordinate);
    }

    /**
     * @param method           a method of a resolver class
     * @param declared         the declared coordinate by method signature for the class, or {@code null} when no method
     *                         of the class declares one
     * @param accessorPrefixes whether {@code getX} and {@code isX} also bind the field {@code x}
     * @return the names of the fields the method can bind, in any type
     */
    public static List<String> boundNames(JMethod method, @Nullable Map<String, String> declared,
                                          boolean accessorPrefixes) {
        if (isIgnored(method)) {
            return List.of();
        }
        if (declared == null) {
            return FieldNames.ofResolverMethod(method.name(), accessorPrefixes);
        }
        String coordinate = declared.get(method.signature());
        return coordinate == null || coordinate.indexOf('.') < 0 ? List.of()
                : List.of(coordinate.substring(coordinate.indexOf('.') + 1));
    }

    /**
     * @param method   a method of a resolver class
     * @param declared the declared coordinate by method signature for the class, or {@code null} when no method of the
     *                 class declares one
     * @return whether the method declares its coordinate with {@code @GraphQLSchemaCoordinate}
     */
    public static boolean declaresCoordinate(JMethod method, @Nullable Map<String, String> declared) {
        return declared != null && declared.containsKey(method.signature());
    }

    /**
     * @param methods the methods of a resolver class
     * @return the declared coordinate by method signature, without the ignored methods, or {@code null} when no method
     * declares one
     */
    @Nullable
    public static Map<String, String> declaredCoordinates(List<JMethod> methods) {
        Map<String, String> declared = null;
        for (JMethod method : methods) {
            if (!isIgnored(method) && method.annotations().has(AnnotationNames.SCHEMA_COORDINATE)) {
                if (declared == null) {
                    declared = new HashMap<>();
                }
                declared.put(method.signature(), declaredCoordinate(method));
            }
        }
        return declared;
    }

    /**
     * Checks the wrappers of the return type of a method against the type of the field it binds. They are peeled in a
     * fixed order, each at most once: {@code CompletionStage} (field level only), {@code Publisher} (a subscription
     * field must have it, no other field may), {@code DataFetcherResult} and {@code Optional} or a primitive optional
     * (nullable types only).
     *
     * @param model        the type model
     * @param registry     the schema, which tells a custom scalar (that may take {@code Object}) from the other types
     * @param declared     the declared return type, or the type argument of a list at a deeper level
     * @param fieldType    the type of the field, or the element type of a list at a deeper level
     * @param fieldLevel   whether this is the type of the field itself, not an element of a list
     * @param subscription whether the field belongs to the subscription type
     * @param singleResult whether the method is annotated with {@code @SingleResult}, which makes any {@code Publisher}
     *                     it returns a publisher of one value
     * @param suspend      whether the method is a Kotlin {@code suspend} function, whose declared type is the type of
     *                     its value: it returns that value later, so the field is async, and it wraps nothing
     * @return the verdict
     */
    public static ReturnVerdict returnAdaptation(TypeModel model, TypeDefinitionRegistry registry, TypeRef declared,
                                                 Type<?> fieldType, boolean fieldLevel, boolean subscription,
                                                 boolean singleResult, boolean suspend) {
        TypeRef result = declared;
        int depth = 0;
        String outer = null;
        boolean stage = false;
        ReturnVerdict.Reactive reactive = ReturnVerdict.Reactive.NONE;

        if (suspend && fieldLevel) {
            if (subscription) {
                return ReturnVerdict.failed(WrapperRules.suspendOnSubscription());
            }
            if (isAssignableTo(model, result, COMPLETION_STAGE) || isAssignableTo(model, result, PUBLISHER)
                    || isSingleValueType(model, result)) {
                return ReturnVerdict.failed(WrapperRules.suspendWithAsyncReturn(className(result)));
            }
        }

        if (isAssignableTo(model, result, COMPLETION_STAGE)) {
            if (!fieldLevel) {
                return ReturnVerdict.failed(WrapperRules.completionStageInList());
            }
            outer = COMPLETION_STAGE;
            stage = true;
            if (untyped(registry, result, fieldType)) {
                return ReturnVerdict.failed(WrapperRules.missingTypeArgument(COMPLETION_STAGE));
            }
            result = result.typeArguments().get(0);
            depth++;
        }

        boolean flow = isAssignableTo(model, result, FLOW);
        if (flow && !(fieldLevel && subscription)) {
            return ReturnVerdict.failed(WrapperRules.flowOutsideSubscription());
        }
        if (flow && stage) {
            return ReturnVerdict.failed(WrapperRules.cannotWrap(COMPLETION_STAGE, FLOW));
        }
        boolean singleValueType = isSingleValueType(model, result);
        // the RxJava types are not Publishers, they are adapted to one; on a subscription field only a Publisher or a Flow streams
        boolean publisher = flow || isAssignableTo(model, result, PUBLISHER) || singleValueType && !(fieldLevel && subscription);

        if (fieldLevel && subscription) {
            if (!publisher) {
                return ReturnVerdict.failed(WrapperRules.subscriptionNeedsPublisher(className(result)));
            }
            outer = flow ? FLOW : PUBLISHER;
            if (untyped(registry, result, fieldType)) {
                return ReturnVerdict.failed(WrapperRules.missingTypeArgument(outer));
            }
            result = result.typeArguments().get(0);
            depth++;
        } else if (publisher) {
            if (!fieldLevel) {
                return ReturnVerdict.failed(WrapperRules.publisherInList());
            }
            if (outer != null) {
                return ReturnVerdict.failed(WrapperRules.publisherInCompletionStage());
            }
            boolean valueless = singleValueType && isAnyOf(model, result, WrapperRules.VALUELESS_TYPES);
            boolean multiValue = !singleValueType && !singleResult;
            // a multi-value publisher emits the elements of the list, so its argument is judged against the element type
            Type<?> emitted = multiValue && unwrapNonNull(fieldType) instanceof ListType list ? list.getType() : fieldType;
            if (!valueless && untyped(registry, result, emitted)) {
                return ReturnVerdict.failed(WrapperRules.missingTypeArgument(PUBLISHER));
            }
            if (multiValue) {
                if (!(unwrapNonNull(fieldType) instanceof ListType)) {
                    return ReturnVerdict.failed(WrapperRules.multiValuePublisherNeedsList(SchemaTypes.print(fieldType)));
                }
                return new ReturnVerdict(depth + 1, false, null, ReturnVerdict.Reactive.MULTI, true, null);
            }
            if (valueless) {
                if (fieldType instanceof NonNullType) {
                    return ReturnVerdict.failed(WrapperRules.valuelessAtNonNull(className(result), SchemaTypes.print(fieldType)));
                }
                // a Completable emits no value and has no type argument: the field is null, there is nothing to unwrap or bind
                return new ReturnVerdict(depth, false, null, ReturnVerdict.Reactive.VALUELESS, !subscription, null);
            }
            reactive = ReturnVerdict.Reactive.SINGLE;
            outer = PUBLISHER;
            result = result.typeArguments().get(0);
            depth++;
        }

        if (isAssignableTo(model, result, DATA_FETCHER_RESULT)) {
            outer = DATA_FETCHER_RESULT;
            if (untyped(registry, result, fieldType)) {
                return ReturnVerdict.failed(WrapperRules.missingTypeArgument(DATA_FETCHER_RESULT));
            }
            result = result.typeArguments().get(0);
            depth++;
        }

        if (isType(result, OPTIONAL)) {
            if (fieldType instanceof NonNullType) {
                return ReturnVerdict.failed(WrapperRules.optionalAtNonNull(SchemaTypes.print(fieldType), fieldLevel));
            }
            outer = OPTIONAL;
            if (untyped(registry, result, fieldType)) {
                return ReturnVerdict.failed(WrapperRules.missingTypeArgument(OPTIONAL));
            }
            result = result.typeArguments().get(0);
            depth++;
        }

        boolean primitiveOptional = !result.array() && PRIMITIVE_OPTIONALS.contains(result.rawName());
        if (primitiveOptional) {
            if (fieldType instanceof NonNullType) {
                return ReturnVerdict.failed(
                        WrapperRules.primitiveOptionalAtNonNull(result.rawName(), SchemaTypes.print(fieldType),
                                fieldLevel));
            }
            if (OPTIONAL.equals(outer)) {
                return ReturnVerdict.failed(WrapperRules.optionalCannotWrapPrimitiveOptional(result.rawName()));
            }
        }

        if (outer != null) {
            for (String wrapper : WRAPPERS) {
                if (isAssignableTo(model, result, wrapper)) {
                    return ReturnVerdict.failed(WrapperRules.cannotWrap(outer, wrapper));
                }
            }
        }

        return new ReturnVerdict(depth, primitiveOptional, null, reactive,
                !subscription && (stage || suspend && fieldLevel || reactive != ReturnVerdict.Reactive.NONE), null);
    }

    private static boolean isSingleValueType(TypeModel model, TypeRef type) {
        return isAnyOf(model, type, WrapperRules.SINGLE_VALUE_TYPES);
    }

    private static boolean isAnyOf(TypeModel model, TypeRef type, java.util.List<String> binaryNames) {
        for (String name : binaryNames) {
            if (isAssignableTo(model, type, name)) {
                return true;
            }
        }
        return false;
    }

    // a wrapper without a type argument: the raw type, whose argument the type model reports as Object. An explicit
    // Object argument is a raw wrapper wherever no scalar can take an Object: only a custom scalar may declare Object
    // as an output class, and Optional<Object> then binds. A list, an object type or a built-in scalar cannot take it
    private static boolean untyped(TypeDefinitionRegistry registry, TypeRef wrapper, Type<?> fieldType) {
        if (wrapper.typeArguments().isEmpty()) {
            return true;
        }
        if (!"java.lang.Object".equals(wrapper.typeArguments().get(0).rawName())) {
            return false;
        }
        Type<?> named = fieldType;
        while (named instanceof NonNullType) {
            named = ((NonNullType) named).getType();
        }
        if (!(named instanceof TypeName typeName)) {
            return true;
        }
        return ScalarInfo.isGraphqlSpecifiedScalar(typeName.getName())
                || registry.getType(typeName.getName()).filter(ScalarTypeDefinition.class::isInstance).isEmpty();
    }

    /**
     * A primitive at a nullable position cannot hold the {@code null} that the schema allows there. Whether that is a
     * failure at the severity in force is the caller's decision.
     *
     * @param type    the declared type of the parameter or input property (after its wrappers are peeled)
     * @param nonNull whether the schema position is non-null
     * @return whether a primitive is at a nullable position
     */
    public static boolean nullablePrimitive(TypeRef type, boolean nonNull) {
        return type.primitive() && !type.array() && !nonNull;
    }

    /**
     * @param method a method of a resolver class
     * @return its number of parameters as the contract methods count them: without the continuation of a Kotlin suspend function
     */
    public static int contractArity(JMethod method) {
        List<JParameter> parameters = method.parameters();
        int count = parameters.size();
        if (count > 0 && method.suspend() && "kotlin.coroutines.Continuation".equals(parameters.get(count - 1).type().rawName())) {
            count--;
        }
        return count;
    }

    /**
     * The per-class rules for one resolver class: which methods can bind a field, which coordinates they bind, and for
     * each the argument plan and the return adaptation. A root resolver binds the root fields that carry the name of a
     * method; a method that declares a coordinate binds that coordinate. A type resolver with one source contract also
     * binds fields of the source class's GraphQL type name; where that name cannot identify a schema type, only a declared
     * coordinate binds it.
     *
     * @param schema     the schema
     * @param model      the type model
     * @param resolver   the resolver class
     * @param sourceType the binary name of the source type of a type resolver, or {@code null}
     * @param accessorPrefixes whether {@code getX} and {@code isX} also bind the field {@code x}
     * @return the verdict
     */
    public static ClassVerdict check(SchemaModel schema, TypeModel model, JClass resolver,
                                     @Nullable String sourceType, boolean accessorPrefixes) {
        List<JMethod> bindable = resolver.bindableMethods();
        Map<String, String> declared = declaredCoordinates(bindable);
        boolean root = resolver.annotations().has(AnnotationNames.ROOT_RESOLVER);
        Set<String> rootTypes = schema.rootTypeNames();

        List<MethodVerdict> methods = new ArrayList<>();
        for (JMethod method : bindable) {
            if (!isCandidate(method, declared) || isLifecycle(method)) {
                continue;
            }
            List<String> coordinates = new ArrayList<>();
            boolean inferredCoordinates = false;
            if (declared != null) {
                String coordinate = declared.get(method.signature());
                if (coordinate.indexOf('.') > 0 && !contradictsOperation(schema, resolver, method, coordinate)) {
                    coordinates.add(coordinate);
                }
            } else if (root && resolver.markers().admitsRoot(method.name(), contractArity(method))) {
                List<String> names = FieldNames.ofResolverMethod(method.name(), accessorPrefixes);
                new TreeSet<>(operationTypes(schema, resolver, method)).forEach(type -> names.forEach(name -> {
                    if (field(schema, type, name) != null) {
                        coordinates.add(type + "." + name);
                    }
                }));
            } else if (!root && sourceType != null) {
                String typeName = sourceTypeName(model, method, sourceType);
                if (typeName != null && !rootTypes.contains(typeName)) {
                    for (String name : FieldNames.ofResolverMethod(method.name(), accessorPrefixes)) {
                        if (field(schema, typeName, name) != null) {
                            coordinates.add(typeName + "." + name);
                            inferredCoordinates = true;
                        }
                    }
                }
            }

            List<FieldVerdict> fields = new ArrayList<>();
            for (String coordinate : coordinates) {
                int dot = coordinate.indexOf('.');
                if (dot < 0) {
                    continue;
                }
                String typeName = coordinate.substring(0, dot);
                FieldDefinition field = field(schema, typeName, coordinate.substring(dot + 1));
                if (field == null) {
                    continue;
                }
                boolean rootField = rootTypes.contains(typeName);
                List<String> argumentNames = field.getInputValueDefinitions().stream()
                        .map(InputValueDefinition::getName)
                        .toList();
                boolean subscription = schema.subscriptionType().filter(typeName::equals).isPresent();
                fields.add(new FieldVerdict(coordinate,
                        arguments(rootField ? null : sourceType, method.parameters(), argumentNames),
                        fieldReturn(model, schema.registry(), method.genericReturnType(), field.getType(), true, subscription,
                                method.annotations().has(AnnotationNames.SINGLE_RESULT), method.suspend())));
            }
            methods.add(new MethodVerdict(method.signature(), coordinates, fields, inferredCoordinates));
        }
        return new ClassVerdict(resolver.name(), methods);
    }

    @Nullable
    static String sourceTypeName(TypeModel model, JMethod method, String sourceType) {
        List<JParameter> parameters = method.parameters();
        if (parameters.isEmpty() || !sourceType.equals(parameters.get(0).type().rawName())) {
            return null;
        }
        JClass source = model.resolve(TypeRef.of(sourceType));
        String declared = source.annotations().stringValue(AnnotationNames.TYPE, "name")
                .map(String::strip)
                .filter(it -> !it.isEmpty())
                .orElse(null);
        if (declared != null) {
            return declared;
        }
        String name = source.name();
        int separator = Math.max(name.lastIndexOf('.'), name.lastIndexOf('$'));
        return name.substring(separator + 1);
    }

    /**
     * @param schema     the schema
     * @param resolver   a resolver class
     * @param method     one of its methods
     * @param coordinate the coordinate that the method declares
     * @return whether the coordinate is a field of a root type that the contracts of the method do not bind, so that the
     * startup does not bind the method to it
     */
    public static boolean contradictsOperation(SchemaModel schema, JClass resolver, JMethod method, String coordinate) {
        String typeName = coordinate.substring(0, coordinate.indexOf('.'));
        return schema.rootTypeNames().contains(typeName) && !operationTypes(schema, resolver, method).contains(typeName);
    }

    /**
     * @param schema   the schema
     * @param resolver a resolver class
     * @param method   one of its methods
     * @return the names of the root types whose fields the method may bind: the operations of the contracts that declare
     * the method decide, and every root type is open for a method that no marker contract fixes
     */
    public static Set<String> operationTypes(SchemaModel schema, JClass resolver, JMethod method) {
        return schema.rootTypeNames(resolver.markers().operationsOf(method.name(), contractArity(method)));
    }

    /**
     * The return adaptation of a method for a field, level by level as the runtime checks it: the wrappers of the
     * declared type, then, where the field type is a list, the wrappers of the element type with {@code fieldLevel}
     * false, down to the innermost element.
     *
     * @param model        the type model
     * @param registry     the schema
     * @param declared     the declared return type of the method
     * @param fieldType    the type of the field
     * @param fieldLevel   whether the type is the field's own type, not a list element type
     * @param subscription whether the field is a subscription field
     * @param singleResult whether the method returns a single result
     * @param suspend      whether the method is a Kotlin suspend function
     * @return the verdict of the outermost level, carrying the verdict of the element level where the field is a list
     */
    static ReturnVerdict fieldReturn(TypeModel model, TypeDefinitionRegistry registry, TypeRef declared,
                                             Type<?> fieldType, boolean fieldLevel, boolean subscription,
                                             boolean singleResult, boolean suspend) {
        ReturnVerdict verdict = returnAdaptation(model, registry, declared, fieldType, fieldLevel, subscription,
                singleResult, suspend);
        Type<?> unwrapped = fieldType instanceof NonNullType nonNull ? nonNull.getType() : fieldType;
        if (verdict.failure() != null || verdict.primitiveOptional() || verdict.reactive() == ReturnVerdict.Reactive.VALUELESS
                || !(unwrapped instanceof ListType list)) {
            return verdict;
        }
        TypeRef adapted = declared;
        for (int i = 0; i < verdict.depth(); i++) {
            adapted = adapted.typeArguments().get(0);
        }
        if (verdict.reactive() == ReturnVerdict.Reactive.MULTI) {
            // the type reached is the element: the publisher collects its values into the list
            return new ReturnVerdict(verdict.depth(), false, null, verdict.reactive(), verdict.async(),
                    fieldReturn(model, registry, adapted, list.getType(), false, subscription, false, false));
        }
        if (!isAssignableTo(model, adapted, ITERABLE) && !isAssignableTo(model, adapted, ITERATOR)
                || adapted.typeArguments().isEmpty()) {
            return verdict;
        }
        return new ReturnVerdict(verdict.depth(), false, null, verdict.reactive(), verdict.async(),
                fieldReturn(model, registry, adapted.typeArguments().get(0), list.getType(), false, subscription, false, false));
    }

    private static Type<?> unwrapNonNull(Type<?> type) {
        return type instanceof NonNullType nonNull ? nonNull.getType() : type;
    }

    @Nullable
    private static FieldDefinition field(SchemaModel schema, String typeName, String fieldName) {
        List<FieldDefinition> fields = schema.registry().getType(typeName)
                .map(type -> type instanceof ObjectTypeDefinition object ? object.getFieldDefinitions()
                        : type instanceof InterfaceTypeDefinition iface ? iface.getFieldDefinitions()
                        : List.<FieldDefinition>of())
                .orElse(List.of());
        return fields.stream().filter(it -> it.getName().equals(fieldName)).findFirst().orElse(null);
    }

    private static boolean isAssignableTo(TypeModel model, TypeRef type, String binaryName) {
        return !type.array() && !type.primitive()
                && (type.rawName().equals(binaryName) || model.resolve(type).isAssignableTo(binaryName));
    }

    // Class#getName: the descriptor form for an array, which is how the messages have always named one
    private static String className(TypeRef type) {
        if (!type.array()) {
            return type.rawName();
        }
        if (type.rawName().startsWith("[")) {
            return "[" + type.rawName();
        }
        if (type.primitive()) {
            return "[" + switch (type.rawName()) {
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
        return "[L" + type.rawName() + ";";
    }

    /**
     * A {@code DataLoader} without key and value types: raw, or declared with {@code Object} for both, which a raw type is
     * at run time and cannot be told from.
     */
    private static boolean untypedDataLoader(TypeRef type) {
        List<TypeRef> arguments = type.typeArguments();
        return arguments.size() != 2 || (OBJECT.equals(arguments.get(0).rawName()) && OBJECT.equals(arguments.get(1).rawName()));
    }

    private static boolean isType(TypeRef type, String binaryName) {
        return !type.array() && type.rawName().equals(binaryName);
    }

    /**
     * An argument of a schema field.
     *
     * @param name     the argument name
     * @param typeName the name of the argument type, without wrappers
     */
    public record SchemaArgument(String name, String typeName) {
    }
}

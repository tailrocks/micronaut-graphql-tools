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

import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.context.BeanContext;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.binding.internal.manifest.ManifestRenderer;
import io.micronaut.graphql.tools.binding.internal.manifest.SchemaHash;
import io.micronaut.graphql.tools.generated.GraphQLGeneratedBindings;
import io.micronaut.graphql.tools.internal.exceptions.configuration.GeneratedBindingsMismatchException;
import io.micronaut.graphql.tools.internal.resolver.ArgumentDefinition;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import io.micronaut.inject.ExecutableMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;

/** The schema-matched generated candidates and the subset accepted during one runtime bind. */
@Internal
public final class GeneratedBindingsIndex implements GraphQLGeneratedBindings.Registrar {

    private static final String PROJECTION_FORMAT = "# graphql-binding-index-candidates 1";
    private static final Logger LOG = LoggerFactory.getLogger(GeneratedBindingsIndex.class);
    private final String schemaSha256;
    private final TreeSet<String> projectionLines = new TreeSet<>();
    private final TreeSet<String> selectedProjectionLines = new TreeSet<>();
    private final Map<Object, String> projectionByBinding = new java.util.IdentityHashMap<>();
    private final Map<String, List<ResolverBinding>> roots = new HashMap<>();
    private final Map<String, List<ResolverBinding>> typeResolvers = new HashMap<>();
    private final Map<String, List<PropertyBinding>> properties = new HashMap<>();
    private final Map<String, List<InputBinding>> inputs = new HashMap<>();
    private final Map<String, List<EnumBinding>> enums = new HashMap<>();
    private final Map<String, List<AbstractTypeBinding>> abstractTypes = new HashMap<>();
    private final Map<String, List<ScalarBinding>> scalars = new HashMap<>();

    private GeneratedBindingsIndex(String schemaSha256) {
        this.schemaSha256 = schemaSha256;
    }

    /**
     * Selects contributions whose fingerprint matches the customized schema before extensions are folded.
     *
     * @param context the application context
     * @param registry the original registry, including its separate extension definitions
     * @param strict whether a mismatch fails startup
     * @return the selected contributions, or the empty index when no matching generated bindings exist
     */
    public static GeneratedBindingsIndex select(BeanContext context, TypeDefinitionRegistry registry, boolean strict) {
        Collection<GraphQLGeneratedBindings> found = context.getBeansOfType(GraphQLGeneratedBindings.class);
        if (found.isEmpty()) {
            return new GeneratedBindingsIndex("");
        }

        String actual = SchemaHash.sha256(registry, GraphQLSpecifiedDirectives::isProvided);
        List<GraphQLGeneratedBindings> candidates = found.stream()
                .sorted(Comparator.comparing(GraphQLGeneratedBindings::getSchemaSha256)
                        .thenComparing(it -> it.getClass().getName()))
                .toList();
        List<GraphQLGeneratedBindings> matching = candidates.stream()
                .filter(it -> actual.equals(it.getSchemaSha256()))
                .toList();
        if (matching.isEmpty()) {
            List<String> expected = candidates.stream().map(GraphQLGeneratedBindings::getSchemaSha256)
                    .map(String::valueOf).distinct().sorted().toList();
            String message = "The generated binding index fingerprint " + expected + " does not match the runtime schema "
                    + actual + ".";
            if (strict) {
                throw new GeneratedBindingsMismatchException(message + " Fix: regenerate the binding index from the schema "
                        + "that the application loads.");
            }
            LOG.warn("{} {} The ordinary runtime binder will be used.", BindingCode.GENERATED_SCHEMA_MISMATCH.tag(message),
                    "Strict mode is off.");
            return new GeneratedBindingsIndex("");
        }

        GeneratedBindingsIndex result = new GeneratedBindingsIndex(actual);
        matching.forEach(it -> it.register(result));
        return result;
    }

    /**
     * @return the projection of the matching generated candidate index, or no lines when none matched
     */
    public List<String> renderProjection() {
        return render(projectionLines);
    }

    /**
     * @return the generated contributions the startup binder accepted and used
     */
    public List<String> renderSelectedProjection() {
        return render(selectedProjectionLines);
    }

    private List<String> render(TreeSet<String> lines) {
        if (schemaSha256.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(lines.size() + 3);
        result.add(PROJECTION_FORMAT);
        result.add("# schema-sha256: " + schemaSha256);
        result.add("# subject -> kind ; candidate ; plan ; source");
        result.addAll(lines);
        return List.copyOf(result);
    }

    private void projection(Object binding, String subject, String kind, String candidate, String plan,
                            String sourceLocation) {
        String line = ManifestRenderer.line(subject, kind, candidate, plan, sourceLocation);
        projectionLines.add(line);
        projectionByBinding.put(binding, line);
    }

    /**
     * Records a generated contribution after the corresponding runtime binding has accepted it.
     *
     * @param binding the candidate that the binder used
     */
    public void selected(Object binding) {
        String line = projectionByBinding.get(binding);
        if (line != null) {
            selectedProjectionLines.add(line);
        }
    }

    /**
     * @param coordinate the field coordinate
     * @param beanType the selected resolver bean type
     * @return a candidate whose contract the selected resolver implements, or empty
     */
    public Optional<ResolverBinding> root(String coordinate, Class<?> beanType) {
        return resolver(roots, coordinate, beanType);
    }

    /**
     * @param coordinate the field coordinate
     * @param beanType the selected resolver bean type
     * @return a candidate whose contract the selected resolver implements, or empty
     */
    public Optional<ResolverBinding> typeResolver(String coordinate, Class<?> beanType) {
        return resolver(typeResolvers, coordinate, beanType);
    }

    private static Optional<ResolverBinding> resolver(Map<String, List<ResolverBinding>> bindings, String coordinate,
                                                        Class<?> beanType) {
        return bindings.getOrDefault(coordinate, List.of()).stream()
                .filter(it -> it.contractType().isAssignableFrom(beanType))
                .filter(it -> it.contractMethod().isPresent())
                .findFirst();
    }

    /**
     * @param coordinate the field coordinate
     * @param ownerType the class selected by the binder
     * @return a property candidate for that exact generated class
     */
    public Optional<PropertyBinding> property(String coordinate, Class<?> ownerType) {
        return properties.getOrDefault(coordinate, List.of()).stream()
                .filter(it -> it.ownerType() == ownerType)
                .findFirst();
    }

    /**
     * @param typeName the schema input type name
     * @param inputType the class selected by the binder
     * @return a constructor candidate for that exact generated class
     */
    public Optional<InputBinding> input(String typeName, Class<?> inputType) {
        return inputs.getOrDefault(typeName, List.of()).stream()
                .filter(it -> it.inputType() == inputType)
                .findFirst();
    }

    /**
     * @param typeName the schema enum type name
     * @param enumType the class selected by the binder
     * @return a values candidate for that exact generated enum
     */
    public Optional<EnumBinding> enumValues(String typeName, Class<?> enumType) {
        return enums.getOrDefault(typeName, List.of()).stream()
                .filter(it -> it.enumType() == enumType)
                .findFirst();
    }

    /**
     * @param typeName the abstract type name
     * @return its generated member mapping candidates
     */
    public List<AbstractTypeBinding> abstractTypes(String typeName) {
        return abstractTypes.getOrDefault(typeName, List.of());
    }

    /**
     * @param typeName the abstract schema type name
     * @param abstractType the class selected by the runtime binder
     * @return the generated member mapping for that exact class, or empty
     */
    public Optional<AbstractTypeBinding> abstractType(String typeName, Class<?> abstractType) {
        return abstractTypes(typeName).stream().filter(it -> it.abstractType() == abstractType).findFirst();
    }

    /**
     * @param typeName the scalar name
     * @return its generated class assumptions
     */
    public List<ScalarBinding> scalars(String typeName) {
        return scalars.getOrDefault(typeName, List.of());
    }

    /**
     * Marks a generated scalar class assumption when the runtime scalar mapping supports it. The runtime mapping remains
     * authoritative and still checks every actual input and output class.
     *
     * @param typeName the schema scalar name
     * @param mapping the runtime scalar mapping
     * @param input whether the current use is an input
     */
    public void selectScalarAssumptions(String typeName, GraphQLScalarMapping mapping, boolean input) {
        for (ScalarBinding binding : scalars(typeName)) {
            boolean supported = input ? mapping.isInputClass(binding.javaType()) : mapping.isOutputClass(binding.javaType());
            if (supported) {
                selected(binding);
            }
        }
    }

    @Override
    public <T> void root(String coordinate, Class<T> contractType, String methodName, List<Class<?>> parameterTypes,
                         List<String> parameterPlan, String sourceLocation,
                         GraphQLGeneratedBindings.ResolverCall<T> call) {
        ResolverBinding binding = new ResolverBinding(contractType, methodName, parameterTypes, parameterPlan, sourceLocation, call);
        roots.computeIfAbsent(coordinate, ignored -> new ArrayList<>()).add(binding);
        projection(binding, coordinate, "root", contractType.getName() + "#" + methodName,
                String.join(",", parameterPlan), sourceLocation);
    }

    @Override
    public <T> void typeResolver(String coordinate, Class<T> contractType, String methodName, List<Class<?>> parameterTypes,
                                 List<String> parameterPlan, String sourceLocation,
                                 GraphQLGeneratedBindings.ResolverCall<T> call) {
        ResolverBinding binding = new ResolverBinding(contractType, methodName, parameterTypes, parameterPlan, sourceLocation, call);
        typeResolvers.computeIfAbsent(coordinate, ignored -> new ArrayList<>()).add(binding);
        projection(binding, coordinate, "resolver", contractType.getName() + "#" + methodName,
                String.join(",", parameterPlan), sourceLocation);
    }

    @Override
    public <T> void property(String coordinate, Class<T> ownerType, String memberName, boolean trivial,
                             String sourceLocation, GraphQLGeneratedBindings.PropertyReader<T> read) {
        PropertyBinding binding = new PropertyBinding(ownerType, memberName, trivial, sourceLocation, read);
        properties.computeIfAbsent(coordinate, ignored -> new ArrayList<>()).add(binding);
        projection(binding, coordinate, "property", ownerType.getName() + "#" + memberName,
                "trivial=" + trivial, sourceLocation);
    }

    @Override
    public <T> void input(String typeName, Class<T> inputType, List<String> fieldOrder, String sourceLocation,
                          GraphQLGeneratedBindings.InputConstructor<T> construct) {
        InputBinding binding = new InputBinding(inputType, fieldOrder, sourceLocation, construct);
        inputs.computeIfAbsent(typeName, ignored -> new ArrayList<>()).add(binding);
        projection(binding, typeName, "input", inputType.getName(), String.join(",", fieldOrder), sourceLocation);
    }

    @Override
    public <E extends Enum<E>> void enumValues(String typeName, Class<E> enumType, Map<String, E> values,
                                               String sourceLocation) {
        EnumBinding binding = new EnumBinding(enumType, values, sourceLocation);
        enums.computeIfAbsent(typeName, ignored -> new ArrayList<>()).add(binding);
        String plan = new TreeMap<>(values).entrySet().stream().map(it -> it.getKey() + "=" + it.getValue().name())
                .collect(java.util.stream.Collectors.joining(","));
        projection(binding, typeName, "enum", enumType.getName(), plan, sourceLocation);
    }

    @Override
    public void typeResolver(String typeName, String kind, Class<?> abstractType, Map<String, Class<?>> members,
                             String sourceLocation) {
        AbstractTypeBinding binding = new AbstractTypeBinding(kind, abstractType, members, sourceLocation);
        abstractTypes.computeIfAbsent(typeName, ignored -> new ArrayList<>()).add(binding);
        String plan = new TreeMap<>(members).entrySet().stream().map(it -> it.getKey() + "=" + it.getValue().getName())
                .collect(java.util.stream.Collectors.joining(","));
        projection(binding, typeName, kind, abstractType.getName(), plan, sourceLocation);
    }

    @Override
    public void scalar(String typeName, Class<?> javaType, String sourceLocation) {
        ScalarBinding binding = new ScalarBinding(javaType, sourceLocation);
        scalars.computeIfAbsent(typeName, ignored -> new ArrayList<>()).add(binding);
        projection(binding, typeName, "scalar-assumption", javaType.getName(), "runtime-authoritative", sourceLocation);
    }

    /**
     * A generated resolver method that is still checked against the selected method and its argument plan.
     *
     * @param contractType the resolver contract class
     * @param methodName the contract method name
     * @param parameterTypes the parameter classes
     * @param parameterPlan the argument plan
     * @param sourceLocation the schema source location
     * @param call the direct call
     */
    public record ResolverBinding(Class<?> contractType, String methodName, List<Class<?>> parameterTypes,
                                  List<String> parameterPlan, String sourceLocation,
                                  GraphQLGeneratedBindings.ResolverCall<?> call) {

        public ResolverBinding {
            Objects.requireNonNull(contractType, "contractType");
            Objects.requireNonNull(methodName, "methodName");
            parameterTypes = List.copyOf(parameterTypes);
            parameterPlan = List.copyOf(parameterPlan);
            Objects.requireNonNull(sourceLocation, "sourceLocation");
            Objects.requireNonNull(call, "call");
        }

        /**
         * @return the generated contract method signature, if this index declares one
         */
        public Optional<List<Class<?>>> contractMethod() {
            return methodName.isEmpty() ? Optional.empty() : Optional.of(parameterTypes);
        }

        public boolean matches(ExecutableMethod<Object, ?> executable, List<ArgumentDefinition> arguments) {
            if (executable.isSuspend() || !methodName.equals(executable.getName())
                    || !matchesSignature(executable) || parameterPlan.size() != arguments.size()) {
                return false;
            }
            for (int i = 0; i < arguments.size(); i++) {
                if (!parameterPlan.get(i).equals(slot(arguments.get(i)))) {
                    return false;
                }
            }
            return true;
        }

        private boolean matchesSignature(ExecutableMethod<Object, ?> executable) {
            List<Class<?>> actual = new ArrayList<>(executable.getArguments().length);
            for (var argument : executable.getArguments()) {
                actual.add(argument.getType());
            }
            return contractMethod().filter(actual::equals).isPresent();
        }

        private static String slot(ArgumentDefinition argument) {
            return switch (argument.getKind()) {
                case SOURCE -> "SOURCE";
                case ENVIRONMENT -> "ENVIRONMENT";
                case ARGUMENT -> "ARGUMENT:" + argument.getName();
                default -> "UNSUPPORTED:" + argument.getKind() + ":" + argument.getName();
            };
        }
    }

    /**
     * A generated model accessor.
     *
     * @param ownerType the class that owns the member
     * @param memberName the accessor or component name
     * @param trivial whether the accessor is a plain read
     * @param sourceLocation the schema source location
     * @param read the direct read
     */
    public record PropertyBinding(Class<?> ownerType, String memberName, boolean trivial, String sourceLocation,
                                  GraphQLGeneratedBindings.PropertyReader<?> read) {

        public PropertyBinding {
            Objects.requireNonNull(ownerType, "ownerType");
            Objects.requireNonNull(memberName, "memberName");
            Objects.requireNonNull(sourceLocation, "sourceLocation");
            Objects.requireNonNull(read, "read");
        }

        /**
         * Reads the property from a source that was checked against {@link #ownerType()} at binding time.
         *
         * @param source the model instance
         * @return the property value
         */
        @SuppressWarnings("unchecked")
        public Object read(Object source) {
            return ((GraphQLGeneratedBindings.PropertyReader<Object>) read).read(source);
        }
    }

    /**
     * A generated input constructor.
     *
     * @param inputType the input class
     * @param fieldOrder the constructor field order
     * @param sourceLocation the schema source location
     * @param construct the direct construction
     */
    public record InputBinding(Class<?> inputType, List<String> fieldOrder, String sourceLocation,
                               GraphQLGeneratedBindings.InputConstructor<?> construct) {

        public InputBinding {
            Objects.requireNonNull(inputType, "inputType");
            fieldOrder = List.copyOf(fieldOrder);
            Objects.requireNonNull(sourceLocation, "sourceLocation");
            Objects.requireNonNull(construct, "construct");
        }

        /**
         * Constructs the input through its generated constructor.
         *
         * @param values values in the registered constructor order
         * @return the input instance
         */
        @SuppressWarnings("unchecked")
        public Object construct(Object[] values) {
            return ((GraphQLGeneratedBindings.InputConstructor<Object>) construct).construct(values);
        }
    }

    /**
     * The generated constants of an enum.
     *
     * @param enumType the enum class
     * @param values the constants by schema name
     * @param sourceLocation the schema source location
     */
    public record EnumBinding(Class<?> enumType, Map<String, ?> values, String sourceLocation) {

        public EnumBinding {
            Objects.requireNonNull(enumType, "enumType");
            values = Map.copyOf(values);
            Objects.requireNonNull(sourceLocation, "sourceLocation");
        }
    }

    /**
     * Generated object classes of one union or interface.
     *
     * @param kind union or interface
     * @param abstractType the abstract type class
     * @param members the member classes by type name
     * @param sourceLocation the schema source location
     */
    public record AbstractTypeBinding(String kind, Class<?> abstractType, Map<String, Class<?>> members, String sourceLocation) {

        public AbstractTypeBinding {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(abstractType, "abstractType");
            members = Map.copyOf(members);
            Objects.requireNonNull(sourceLocation, "sourceLocation");
        }
    }

    /**
     * A generated assumption about one scalar class.
     *
     * @param javaType the scalar class
     * @param sourceLocation the schema source location
     */
    public record ScalarBinding(Class<?> javaType, String sourceLocation) {

        public ScalarBinding {
            Objects.requireNonNull(javaType, "javaType");
            Objects.requireNonNull(sourceLocation, "sourceLocation");
        }
    }
}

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
package io.micronaut.graphql.tools.security.internal;

import graphql.schema.DataFetcher;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.core.beans.BeanMethod;
import io.micronaut.core.beans.BeanProperty;
import io.micronaut.core.naming.NameUtils;
import io.micronaut.core.naming.Named;
import io.micronaut.core.reflect.ReflectionUtils;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.execution.FieldDescriptor;
import io.micronaut.graphql.tools.execution.GraphQLFieldFetcherDecorator;
import io.micronaut.graphql.tools.security.GraphQLSecurity;
import io.micronaut.inject.annotation.EvaluatedAnnotationValue;
import io.micronaut.security.annotation.Secured;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.rules.SecurityRule;
import io.micronaut.security.token.DefaultRolesFinder;
import io.micronaut.security.token.RolesFinder;
import jakarta.inject.Singleton;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Decides at startup, for each field, whether it is secured. The nearest {@code @Secured} decides alone: that of the member that
 * serves the field, else that of the resolver class, else that of the class bound to the object type.
 * A field with no {@code @Secured} on any of them, or with one that allows anonymous callers, keeps the fetcher it was offered: the same instance, with nothing
 * added to the call. A field with the annotation gets a {@link SecuredDataFetcher} that holds the decision, computed here.
 *
 * <p>A type that is bound to a contract interface is checked against the contract. A class declared as an implementation of the
 * contract that asks for something else would not be heard, so it fails the start: every rule of the implementation that
 * may decide the field is compared with the rule of the contract.</p>
 */
@Internal
@Singleton
@Requires(classes = {Secured.class, Authentication.class})
@Requires(property = GraphQLSecurity.PREFIX + ".enabled", value = "true", defaultValue = "true")
final class SecuredFieldDecorator implements GraphQLFieldFetcherDecorator {

    private static final String EXPRESSION_PREFIX = "#{";
    private static final String[] NO_VALUES = new String[0];

    // Micronaut Security reads these only after its annotation processor has mapped them to @Secured. @PermitAll is not listed:
    // without the mapping it asks for nothing that would be missing.
    private static final List<String> STANDARD_ANNOTATIONS = List.of(
            "jakarta.annotation.security.RolesAllowed", "jakarta.annotation.security.DenyAll",
            "javax.annotation.security.RolesAllowed", "javax.annotation.security.DenyAll");

    private final RolesFinder rolesFinder;

    // the classes declared as implementations of a contract, read once for each contract at startup
    private final Map<Class<?>, List<BeanIntrospection<Object>>> implementations = new ConcurrentHashMap<>();

    // the first type above a class with an annotation that nothing would check, searched once for each class at startup
    private final Map<Class<?>, Optional<BeanIntrospection<?>>> uncheckedAbove = new ConcurrentHashMap<>();

    /**
     * @param rolesFinder the {@code RolesFinder} bean of the context, so that an application that replaces it decides on the
     *                    roles of secured fields as it does on those of routes. The default bean keeps the plain lookup, and so
     *                    does a context without the bean (Micronaut Security switched off)
     */
    SecuredFieldDecorator(@Nullable RolesFinder rolesFinder) {
        this.rolesFinder = rolesFinder == null || rolesFinder.getClass() == DefaultRolesFinder.class ? null : rolesFinder;
    }

    @Override
    public boolean decoratesFieldsWithoutArguments() {
        return true;
    }

    @Override
    public boolean decoratesTrivialFields() {
        return true;
    }

    @Override
    @NonNull
    public DataFetcher<Object> decorate(@NonNull FieldDescriptor field, @NonNull DataFetcher<Object> fetcher) {
        // each level is checked by itself: a rule on one says nothing about an annotation on the other
        AnnotationMetadata member = field.annotationMetadata();
        FieldDescriptor.ModelBinding model = field.model();
        AnnotationMetadata type = model == null ? AnnotationMetadata.EMPTY_METADATA : model.introspection().getAnnotationMetadata();
        check(member, "the resolver member " + field.resolver(), field);
        if (model != null) {
            check(type, "the class " + model.introspection().getBeanType().getName(), field);
            checkSupertypes(model.introspection(), field);
        }
        // a stereotype counts: an annotation of the application that carries @Secured is a rule, as it is for a route
        Access access = Access.of(member.hasStereotype(Secured.class) ? member : type);
        if (model != null && model.member() instanceof BeanProperty<?, ?>) {
            checkNamingGetters(field, model.introspection(), access);
        }
        if (model != null && model.introspection().getBeanType().isInterface()) {
            checkImplementations(field, model, access);
        }
        if (access == null) {
            return fetcher;
        }
        return new SecuredDataFetcher(fetcher, field.coordinates().toString(), access.authenticated(), access.roles(), rolesFinder);
    }

    private static void check(AnnotationMetadata metadata, String subject, FieldDescriptor field) {
        if (isExpression(metadata)) {
            rejectExpression(subject, field);
        }
        String annotation = unmapped(metadata);
        if (annotation != null) {
            throw new ConfigurationException("@" + annotation + " on " + subject + " (field " + field.coordinates()
                    + ") has no @Secured, so nothing would check it. Add "
                    + "io.micronaut.security:micronaut-security-annotations to the annotation processor path, which maps the jakarta.annotation.security annotations to "
                    + "@Secured, or use @Secured");
        }
    }

    private static boolean isExpression(AnnotationMetadata metadata) {
        if (metadata.getAnnotation(Secured.class) instanceof EvaluatedAnnotationValue<?>) {
            return true;
        }
        for (String value : values(metadata)) {
            if (value.startsWith(EXPRESSION_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    // The member is checked on its own first: a @Secured of its class says nothing about an annotation of the member.
    @Nullable
    private static String unmapped(AnnotationMetadata metadata) {
        for (String annotation : STANDARD_ANNOTATIONS) {
            if (metadata.hasDeclaredStereotype(annotation) && !metadata.hasDeclaredStereotype(Secured.class)
                    || metadata.hasStereotype(annotation) && !metadata.hasStereotype(Secured.class)) {
                return annotation.substring(annotation.lastIndexOf('.') + 1);
            }
        }
        return null;
    }

    // the value of the nearest @Secured, never of two together: as the rule of Micronaut Security reads them for a route
    private static String[] values(AnnotationMetadata metadata) {
        return metadata.getValue(Secured.class, String[].class).orElse(NO_VALUES);
    }

    // A getter that names the field gives the property its name, but it need not be the method that reads the property: a record
    // is read by the accessor of the component. A rule on such a getter would not be heard.
    private static void checkNamingGetters(FieldDescriptor field, BeanIntrospection<?> introspection, @Nullable Access access) {
        for (BeanMethod<?, ?> method : introspection.getBeanMethods()) {
            AnnotationMetadata metadata = method.getAnnotationMetadata();
            boolean ruled = metadata.hasDeclaredStereotype(Secured.class)
                    || STANDARD_ANNOTATIONS.stream().anyMatch(metadata::hasDeclaredStereotype);
            if (ruled && method.getArguments().length == 0
                    && namesField(method, introspection, field.coordinates().getFieldName())
                    && differs(metadata, access)) {
                throw new ConfigurationException("The method " + method.getName() + "() of " + introspection.getBeanType().getName()
                        + " names the field " + field.coordinates() + " and has a rule, but the field is read by " + field.resolver()
                        + ", so the rule would not be checked. Put @GraphQLField and the rule on the member that is read");
            }
        }
    }

    // without a value the annotation stands for the property that the getter is called after
    private static boolean namesField(BeanMethod<?, ?> method, BeanIntrospection<?> introspection, String field) {
        AnnotationMetadata metadata = method.getAnnotationMetadata();
        return metadata.hasDeclaredAnnotation(GraphQLField.class)
                && metadata.stringValue(GraphQLField.class).filter(value -> !value.isEmpty()).map(field::equals)
                        .orElseGet(() -> names(method.getName(), readPrefixes(introspection, introspection)).contains(field));
    }

    private void checkImplementations(FieldDescriptor field, FieldDescriptor.ModelBinding model, @Nullable Access access) {
        Named member = model.member();
        // a resolver serves the field with a rule of its own, which holds whatever class the object is
        if (member == null && field.annotationMetadata().hasStereotype(Secured.class)) {
            return;
        }
        Class<?> contract = model.introspection().getBeanType();
        AnnotationMetadata contractType = model.introspection().getAnnotationMetadata();
        for (BeanIntrospection<Object> implementation : implementations.computeIfAbsent(contract, SecuredFieldDecorator::implementationsOf)) {
            checkSupertypes(implementation, field);
            // Every rule of the implementation that may decide the field is compared with the rule of the contract: that of
            // the class, and that of each member that may serve the field. The introspections do not always tell which
            // member it is, so none is left out.
            Optional<String> differing = Stream.concat(
                            Stream.of(new Placed("the class", classRule(implementation.getAnnotationMetadata(), contractType))),
                            counterparts(model.introspection(), implementation, member)
                                    .map(it -> new Placed(it.place(), ownRule(it.rule(), contractType))))
                    .filter(it -> it.rule() != null && differs(it.rule(), access))
                    .map(Placed::place)
                    .findFirst();
            if (differing.isPresent()) {
                throw new ConfigurationException("The class " + implementation.getBeanType().getName() + " has a rule for the field "
                        + field.coordinates() + " that differs from the rule of the contract " + contract.getName() + ". The differing "
                        + "rule is on " + differing.get() + ". The type is bound to the contract, so only the rule of the contract is "
                        + "checked. State the rules on the contract, and take the differing one off the implementation");
            }
        }
    }

    private static boolean differs(AnnotationMetadata rule, @Nullable Access access) {
        return unmapped(rule) != null || isExpression(rule) || !Objects.equals(Access.of(rule), access);
    }

    // The jakarta annotations are not inherited, so those of a type above are only seen in its own introspection. A rule that
    // the class states itself is nearer than any of them.
    private void checkSupertypes(BeanIntrospection<?> introspection, FieldDescriptor field) {
        if (introspection.getAnnotationMetadata().hasDeclaredStereotype(Secured.class)) {
            return;
        }
        Class<?> type = introspection.getBeanType();
        uncheckedAbove.computeIfAbsent(type, SecuredFieldDecorator::uncheckedAbove).ifPresent(above ->
                check(above.getAnnotationMetadata(), "the type " + above.getBeanType().getName() + " above " + type.getName(), field));
    }

    private static Optional<BeanIntrospection<?>> uncheckedAbove(Class<?> type) {
        return supertypes(type)
                .distinct()
                .<BeanIntrospection<?>>flatMap(above -> BeanIntrospector.SHARED.findIntrospection(above).stream())
                .filter(found -> isExpression(found.getAnnotationMetadata()) || unmapped(found.getAnnotationMetadata()) != null)
                .findFirst();
    }

    private static Stream<Class<?>> supertypes(Class<?> type) {
        return Stream.<Class<?>>concat(Stream.ofNullable(type.getSuperclass()), Arrays.stream(type.getInterfaces()))
                .flatMap(above -> Stream.concat(Stream.of(above), supertypes(above)));
    }

    // a class may repeat the rule of the class of the contract: that asks for nothing of its own
    @Nullable
    private static AnnotationMetadata classRule(AnnotationMetadata metadata, AnnotationMetadata contractType) {
        boolean repeated = unmapped(metadata) == null && contractType.hasStereotype(Secured.class)
                && Objects.equals(Access.of(metadata), Access.of(contractType));
        return repeated ? null : ownRule(metadata, contractType);
    }

    // the metadata when it holds a rule that is not one inherited from the contract
    @Nullable
    private static AnnotationMetadata ownRule(AnnotationMetadata metadata, AnnotationMetadata contractType) {
        if (unmapped(metadata) != null) {
            return metadata;
        }
        if (!metadata.hasStereotype(Secured.class)) {
            return null;
        }
        boolean inherited = !metadata.hasDeclaredStereotype(Secured.class) && contractType.hasStereotype(Secured.class)
                && Objects.equals(Access.of(metadata), Access.of(contractType));
        return inherited ? null : metadata;
    }

    // The members of the implementation that may run when the member of the contract is called. An introspection lists a
    // getter as a property or as a method, and a property does not say which method reads it, so there can be several.
    private static Stream<Placed> counterparts(BeanIntrospection<?> contract,
                                               BeanIntrospection<Object> implementation,
                                               @Nullable Named member) {
        if (member == null) {
            return Stream.empty();
        }
        Set<String> prefixes = readPrefixes(contract, implementation);
        Set<String> names = names(member.getName(), prefixes);
        boolean method = member instanceof BeanMethod<?, ?>;
        Class<?>[] parameters = member instanceof BeanMethod<?, ?> it ? types(it.getArguments()) : new Class<?>[0];
        List<Placed> found = new ArrayList<>();
        for (BeanMethod<Object, ?> candidate : implementation.getBeanMethods()) {
            // two methods pair by their signature, where a type variable of the contract takes a narrower type; a property
            // and a method pair by what the property may be called
            boolean pairs = method
                    ? candidate.getName().equals(member.getName()) && assignable(parameters, types(candidate.getArguments()))
                    : candidate.getArguments().length == 0 && !Collections.disjoint(names, names(candidate.getName(), prefixes));
            if (pairs) {
                found.add(new Placed(place(candidate), candidate.getAnnotationMetadata()));
            }
        }
        if (parameters.length == 0) {
            for (BeanProperty<Object, Object> candidate : implementation.getBeanProperties()) {
                if (!Collections.disjoint(names, names(candidate.getName(), prefixes))) {
                    found.add(new Placed("its property " + candidate.getName(), candidate.getAnnotationMetadata()));
                }
            }
        }
        return found.stream();
    }

    // the annotations of a listed method include those of its class: only a rule that the method states itself is on it
    private static String place(BeanMethod<Object, ?> method) {
        AnnotationMetadata metadata = method.getAnnotationMetadata();
        if (!metadata.hasDeclaredStereotype(Secured.class)
                && STANDARD_ANNOTATIONS.stream().noneMatch(annotation -> metadata.hasDeclaredStereotype(annotation))) {
            return "the class";
        }
        return "its method " + method.getName() + Arrays.stream(method.getArguments())
                .map(argument -> argument.getType().getSimpleName())
                .collect(Collectors.joining(", ", "(", ")"));
    }

    private static boolean assignable(Class<?>[] parameters, Class<?>[] taken) {
        return parameters.length == taken.length
                && IntStream.range(0, parameters.length).allMatch(i -> parameters[i].isAssignableFrom(taken[i]));
    }

    // the prefixes of a getter: the usual ones, and those the contract or the implementation declares
    private static Set<String> readPrefixes(BeanIntrospection<?> contract, BeanIntrospection<?> implementation) {
        return Stream.of(contract, implementation)
                .flatMap(it -> Arrays.stream(it.getAnnotationMetadata().stringValues(AccessorsStyle.class, "readPrefixes")))
                .filter(prefix -> !prefix.isEmpty())
                .collect(Collectors.toCollection(() -> new HashSet<>(Set.of("get", "is"))));
    }

    // the name of a member, and the property names it stands for as a getter
    private static Set<String> names(String name, Set<String> prefixes) {
        Set<String> names = new HashSet<>();
        names.add(name);
        for (String prefix : prefixes) {
            if (NameUtils.isReaderName(name, prefix)) {
                names.add(NameUtils.getPropertyNameForGetter(name, prefix));
            }
        }
        return names;
    }

    // a primitive as its wrapper: that is what a type variable of a contract takes
    private static Class<?>[] types(Argument<?>[] arguments) {
        return Arrays.stream(arguments)
                .<Class<?>>map(argument -> ReflectionUtils.getWrapperType(argument.getType()))
                .toArray(Class<?>[]::new);
    }

    private static List<BeanIntrospection<Object>> implementationsOf(Class<?> contract) {
        return BeanIntrospector.SHARED.findIntrospections(GraphQLType.class).stream()
                .filter(introspection -> introspection.classValue(GraphQLType.class).filter(contract::equals).isPresent())
                .toList();
    }

    private static void rejectExpression(String subject, FieldDescriptor field) {
        throw new ConfigurationException("@Secured on " + subject + " (field " + field.coordinates() + ") has an expression value "
                + "(one that starts with #{). Micronaut Security evaluates an expression against the HTTP route, and a GraphQL "
                + "field has none, so the module does not evaluate expressions. Use SecurityRule.IS_AUTHENTICATED, "
                + "SecurityRule.IS_ANONYMOUS, SecurityRule.DENY_ALL or role names");
    }

    // the annotations that hold a rule of an implementation, and where they are, for the message
    private record Placed(String place, @Nullable AnnotationMetadata rule) {
    }

    /**
     * What a rule asks of a caller: any sign-in, or one of the roles. Neither for a rule that admits nobody.
     *
     * @param authenticated whether any sign-in is enough
     * @param roles         the roles of which a caller needs one
     */
    private record Access(boolean authenticated, Set<String> roles) {

        // null when the metadata asks nothing: it has no rule, or one that admits anonymous callers
        @Nullable
        static Access of(AnnotationMetadata metadata) {
            if (!metadata.hasStereotype(Secured.class)) {
                return null;
            }
            List<String> values = Arrays.asList(values(metadata));
            if (values.contains(SecurityRule.DENY_ALL)) {
                return new Access(false, Set.of());
            }
            if (values.contains(SecurityRule.IS_ANONYMOUS)) {
                return null;
            }
            if (values.contains(SecurityRule.IS_AUTHENTICATED)) {
                return new Access(true, Set.of());
            }
            return new Access(false, values.stream().collect(Collectors.toUnmodifiableSet()));
        }
    }

}

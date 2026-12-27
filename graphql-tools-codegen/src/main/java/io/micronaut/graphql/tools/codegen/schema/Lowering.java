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
package io.micronaut.graphql.tools.codegen.schema;

import graphql.language.Description;
import graphql.language.EnumTypeDefinition;
import graphql.language.EnumValueDefinition;
import graphql.language.FieldDefinition;
import graphql.language.InputObjectTypeDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ListType;
import graphql.language.NonNullType;
import graphql.language.ObjectTypeDefinition;
import graphql.language.ScalarTypeDefinition;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.language.UnionTypeDefinition;
import io.micronaut.graphql.tools.codegen.BeanConstructor;
import io.micronaut.graphql.tools.codegen.ClientStyle;
import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.Language;
import io.micronaut.graphql.tools.codegen.schema.MergedSchema.MergedType.Kind;
import io.micronaut.graphql.tools.codegen.schema.MergedSchema.MergedType;
import io.micronaut.graphql.tools.codegen.InputOmission;
import io.micronaut.graphql.tools.codegen.Mode;
import io.micronaut.graphql.tools.codegen.ModelStyle;
import io.micronaut.graphql.tools.codegen.NameConstants;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.Origin;
import io.micronaut.graphql.tools.codegen.RootContracts;
import io.micronaut.graphql.tools.codegen.TypeContracts;
import io.micronaut.graphql.tools.codegen.ScalarWireForm;
import io.micronaut.graphql.tools.codegen.UnmappedScalars;
import io.micronaut.graphql.tools.codegen.SealedAbstractTypes;
import io.micronaut.graphql.tools.codegen.internal.KotlinJvmTypes;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Argument;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod;
import io.micronaut.graphql.tools.codegen.ir.EnumType;
import io.micronaut.graphql.tools.codegen.ir.EnumValue;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.InputField;
import io.micronaut.graphql.tools.codegen.ir.InputType;
import io.micronaut.graphql.tools.codegen.ir.Ir;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.NameClass;
import io.micronaut.graphql.tools.codegen.ir.NameConstant;
import io.micronaut.graphql.tools.codegen.ir.ResolverContract;
import io.micronaut.graphql.tools.codegen.ir.shared.ResultShape;
import io.micronaut.graphql.tools.codegen.ir.ScalarType;
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.BuiltinScalar;
import io.micronaut.graphql.tools.codegen.ir.shared.Coordinate;
import io.micronaut.graphql.tools.codegen.ir.shared.Docs;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.Operation;
import io.micronaut.graphql.tools.codegen.ir.shared.Presence;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.ir.shared.Wrapper;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The rules: they lower the merged definitions and the options into the IR. They apply the names, the type mappings, the
 * interface selection and the default contract grouping, and report every problem as a diagnostic instead of stopping at the
 * first one. After this step every decision is in the IR.
 */
final class Lowering {

    static final String TYPE_NAMES_CLASS = "GraphQLTypeNames";
    static final String NAMES_SUFFIX = "Names";
    static final String TYPE_CONSTANT = "TYPE";
    static final String FIELD_SUFFIX = "_FIELD";

    static final String RENAME_ADVICE = "Rename it in the schema, or map it with the option identifierMappings.";
    private static final int MAX_CONSTRUCTOR_SLOTS = 254;
    private static final int MAX_KOTLIN_DEFAULT_METHOD_SLOTS = 255;
    private static final String OBJECT = "java.lang.Object";

    private static final Map<String, BuiltinScalar> BUILTIN = Map.of(
            "ID", BuiltinScalar.ID, "String", BuiltinScalar.STRING, "Int", BuiltinScalar.INT, "Float", BuiltinScalar.FLOAT,
            "Boolean", BuiltinScalar.BOOLEAN);

    private static final List<String> LEGACY_SETTER_SUFFIXES = List.of("Input", "IfNotNull");
    private static final Map<Operation, String> MARKERS = Map.of(
            Operation.QUERY, "io.micronaut.graphql.tools.resolver.QueryResolver",
            Operation.MUTATION, "io.micronaut.graphql.tools.resolver.MutationResolver",
            Operation.SUBSCRIPTION, "io.micronaut.graphql.tools.resolver.SubscriptionResolver");

    private static final String SUPPORTED_RESULT_TARGETS = "The supported targets are a method of a query, mutation or type resolver"
            + " contract, and a property of a generated object type that no interface declares; subscription fields, interface fields,"
            + " fields of types that are not generated and every client model are not supported.";
    private static final String CONTRACT_SUFFIX = "Contract";
    private static final String TYPE_CONTRACT_SUFFIX = "Resolver";
    private static final String COMPLETION_STAGE = "java.util.concurrent.CompletionStage";
    private static final String TYPE_RESOLVER = "io.micronaut.graphql.tools.resolver.TypeResolver";

    private static final Set<String> ROOT_TYPE_NAMES = Set.of("Query", "Mutation", "Subscription");

    private static final Set<String> OBJECT_METHODS = Set.of(
            "clone", "finalize", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait");

    private final Options options;
    private final Map<String, String> inherited;
    private final MergedSchema schema;
    private final List<Diagnostic> diagnostics;
    private final NodeText text;
    private final Map<String, Names> names = new HashMap<>();
    private final Map<String, Operation> rootTypes = new HashMap<>();
    private final Map<String, List<String>> unionsOf = new HashMap<>();
    private final Map<String, List<String>> implementers = new HashMap<>();
    private final Map<String, List<Field>> interfaceFields = new HashMap<>();
    private final Set<String> resolving = new HashSet<>();
    private final Set<String> selectedObjects;
    private final List<Unit> units = new ArrayList<>();
    private final Set<String> usedMappings = new HashSet<>();
    private final Set<String> reachedScalars = new HashSet<>();
    private final Set<Integer> usedOmissionFields = new HashSet<>();
    private final Set<Integer> usedResolverFields = new HashSet<>();
    private final Set<Integer> usedAsyncFields = new HashSet<>();
    private final DataLoaders dataLoaders;
    private final Set<Integer> usedResultFields = new HashSet<>();
    private final Map<String, List<Field>> contracted = new HashMap<>();

    private final OperationDocuments.Parsed operations;
    private final Predicate<String> nonRepeatable;
    private Map<ClientLowering.FragmentModel, String> fragmentModelRenames = Map.of();

    private Lowering(Options options, MergedSchema schema, Map<String, String> inherited, OperationDocuments.Parsed operations,
                     Predicate<String> nonRepeatable, List<Diagnostic> diagnostics) {
        this.options = options;
        this.dataLoaders = new DataLoaders(options.dataLoaderParameters(), names, name -> schema.types.containsKey(name) ? mapping(name) : null, this::error);
        this.nonRepeatable = nonRepeatable; this.operations = operations;
        this.inherited = inherited;
        this.schema = schema; this.diagnostics = diagnostics;
        this.text = new NodeText(options.commentsAsDescriptions(), options.directiveAnnotations().containsKey(NodeText.DEPRECATED));
        this.selectedObjects = selectedObjects(options, schema);
    }

    // an interfaceTypes entry is the SDL name of an object type, or @name for every object type that applies the directive
    private static Set<String> selectedObjects(Options options, MergedSchema schema) {
        Set<String> selected = new HashSet<>();
        for (String entry : options.interfaceTypes()) {
            if (!entry.startsWith("@")) {
                selected.add(entry);
                continue;
            }
            String directive = entry.substring(1);
            for (MergedType type : schema.types.values()) {
                if (applies(type, directive)) {
                    selected.add(type.name);
                }
            }
        }
        return selected;
    }

    static Ir lower(Options options, MergedSchema schema, Map<String, String> inherited, OperationDocuments.Parsed operations,
                    Predicate<String> nonRepeatable, List<Diagnostic> diagnostics) {
        int firstDiagnostic = diagnostics.size();
        Lowering first = new Lowering(options, schema, inherited, operations, nonRepeatable, diagnostics);
        Ir ir = first.lower();
        if (first.fragmentModelRenames.isEmpty()) {
            return ir;
        }
        // Lower again with the final names so references and emitted types agree. Only the diagnostics from this pass are final.
        diagnostics.subList(firstDiagnostic, diagnostics.size()).clear();
        Lowering renamed = new Lowering(options, schema, inherited, operations, nonRepeatable, diagnostics);
        renamed.fragmentModelRenames = first.fragmentModelRenames;
        return renamed.lower();
    }

    private Ir lower() {
        resolveRoots();
        nameTypes();
        relate();
        if (options.mode() == Mode.CLIENT) {
            return client();
        }
        List<ScalarType> scalars = new ArrayList<>();
        List<EnumType> enums = new ArrayList<>();
        List<InputType> inputs = new ArrayList<>();
        List<ModelType> models = new ArrayList<>();
        List<AbstractType> abstractTypes = new ArrayList<>();
        for (MergedType type : schema.types.values()) {
            if (type.kind == Kind.INTERFACE || type.kind == Kind.UNION) {
                warnRootOperationMembers(type);
            }
            switch (type.kind) {
                case SCALAR -> scalar(type, scalars);
                case ENUM -> enumType(type, enums);
                case INPUT -> inputType(type, inputs);
                case OBJECT -> objectType(type, models, abstractTypes);
                case INTERFACE -> interfaceType(type, abstractTypes);
                case UNION -> unionType(type, abstractTypes);
                default -> throw new IllegalStateException(type.kind.name());
            }
        }
        List<ResolverContract> contracts = contracts();
        contracts.addAll(typeContracts());
        List<NameClass> nameClasses = nameClasses();
        if (options.generateBindingIndex()) {
            units.add(new Unit(options.effectiveResolverPackage(), "GraphQLGeneratedBindingsIndex", "the generated binding index", null));
        }
        collisions();
        DirectiveAnnotationCheck.check(options, enums, inputs, models, abstractTypes, contracts, nonRepeatable, diagnostics);
        AccessorNameCheck.check(options, inputs, models, abstractTypes, diagnostics);
        checkOptionEntries();
        return new Ir(enums, inputs, models, abstractTypes, scalars, contracts, nameClasses, List.of(), List.of());
    }

    // client mode: the operations, the result models that they select, and the enums, inputs and scalars that they reach
    private Ir client() {
        ClientLowering client = new ClientLowering(this, schema, diagnostics, fragmentModelRenames);
        ClientLowering.Result result = client.lower(operations);
        List<ScalarType> scalars = new ArrayList<>();
        List<EnumType> enums = new ArrayList<>();
        List<InputType> inputs = new ArrayList<>();
        for (MergedType type : schema.types.values()) {
            if (!result.reached().contains(type.name)) {
                continue;
            }
            switch (type.kind) {
                case SCALAR -> scalar(type, scalars);
                case ENUM -> enumType(type, enums);
                case INPUT -> inputType(type, inputs);
                default -> {
                }
            }
        }
        if (options.generateInterface()) {
            units.add(new Unit(options.packageName(), options.clientInterface(), "client interface", null));
        }
        if (options.generateClientClass()) {
            units.add(new Unit(options.packageName(), options.effectiveClientClass(), "client class", null));
        }
        fragmentModelRenames = client.fragmentModelRenames(units.stream().map(Unit::folded));
        collisions();
        checkOptionEntries();
        return new Ir(enums, inputs, result.models(), result.abstractTypes(), scalars, List.of(), List.of(), result.operations(), result.fragments());
    }

    Options options() {
        return options;
    }

    NodeText text() {
        return text;
    }

    Names namesOf(String sdlName) {
        return names.get(sdlName);
    }

    // the name of a generated type of a client operation: a result model, a request class or the variables of an operation
    void unit(String packageName, String simpleName, String description, Origin origin) {
        String problem = ReservedNames.typeNameProblem(options.language(), simpleName.substring(simpleName.lastIndexOf('.') + 1));
        if (problem != null) {
            error(Diagnostic.RESERVED_NAME, "The " + description + " cannot be generated as the class " + simpleName + ": it is a "
                    + problem + ". Rename the operation or the field, or set typeNamePrefix or typeNameSuffix.", origin);
        }
        units.add(new Unit(packageName, simpleName, description, origin));
    }

    private boolean isRoot(MergedType type) {
        return rootTypes.containsKey(type.name);
    }

    // whether a field of the object type has a mapping of its own, which a member that reads several object types would not apply
    boolean mapsFieldOf(String typeName) {
        String prefix = typeName + ".";
        return options.typeMappings().keySet().stream().anyMatch(key -> key.startsWith(prefix))
                || inherited.keySet().stream().anyMatch(key -> key.startsWith(prefix));
    }

    private String mapping(String name) {
        String mapped = options.typeMappings().get(name);
        if (mapped == null) {
            mapped = inherited.get(name);
        }
        if (mapped == null && !BUILTIN.containsKey(name)) {
            MergedType type = schema.types.get(name);
            if (type == null || type.kind == Kind.SCALAR) {
                mapped = CompatibilityProfile.scalarClass(options, name);
            }
            if (mapped == null && type != null && type.kind == Kind.SCALAR && options.mode() == Mode.CLIENT && options.unmappedScalars() == UnmappedScalars.OBJECT) {
                mapped = OBJECT;
            }
        }
        return mapped;
    }

    // the wire form of a custom scalar in client mode: the one that scalarWireForms names when its class supports it, else the preset of
    // the class; a form that the class does not support is reported by scalar()
    private ScalarWireForm wireForm(String name, String className) {
        MergedType type = schema.types.get(name);
        if (options.mode() != Mode.CLIENT || type == null || type.kind != Kind.SCALAR) {
            return null;
        }
        String named = options.scalarWireForms().get(name);
        if (options.scalarCodecs().containsKey(name)) {
            return null;
        }
        if (named == null) {
            return CompatibilityProfile.wireForm(options, className);
        }
        for (ScalarWireForm form : ScalarWireForm.supportedBy(className)) {
            if (form.name().equals(named)) {
                return form;
            }
        }
        return null;
    }

    private void checkWireForm(MergedType type, String className) {
        String named = options.scalarWireForms().get(type.name);
        if (named == null || options.scalarCodecs().containsKey(type.name) || wireForm(type.name, className) != null) {
            return;
        }
        boolean known = Arrays.stream(ScalarWireForm.values()).anyMatch(form -> form.name().equals(named));
        if (known) {
            error(Diagnostic.CLIENT_SCALAR_CONFLICT, "The option scalarWireForms." + type.name + "=" + named + " cannot apply to the scalar '"
                    + type.name + "' (" + type.origin + "): its class " + className + " has "
                    + (ScalarWireForm.supportedBy(className).isEmpty() ? "no wire form" : "only the wire forms "
                    + ScalarWireForm.supportedBy(className))
                    + ". Map the scalar to a class that supports " + named + " with typeMappings." + type.name + ", or change the wire form.",
                    type.origin);
        }
    }

    private boolean customScalar(String name) {
        MergedType type = schema.types.get(name);
        return options.mode() == Mode.CLIENT && type != null && type.kind == Kind.SCALAR;
    }

    private boolean external(String name) {
        return mapping(name) != null;
    }

    void error(String code, String message, Origin origin) {
        diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, code, message, null, origin));
    }

    private void checkOptionEntries() {
        for (int i = 0; i < options.omissionFields().size(); i++) {
            if (!usedOmissionFields.contains(i)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_OMISSION_FIELD,
                        "The option omissionFields." + i + " selects '" + options.omissionFields().get(i)
                        + "', which matches no nullable field of an input type, so it changes nothing.", "omissionFields." + i, null));
            }
        }
        if (options.mode() != Mode.CLIENT && options.typeContracts() != TypeContracts.NONE) {
            for (int i = 0; i < options.resolverFields().size(); i++) {
                if (!usedResolverFields.contains(i)) {
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_RESOLVER_FIELD,
                            "The option resolverFields." + i + " selects '" + options.resolverFields().get(i)
                            + "', which matches no field of a generated object type, so it changes nothing.", "resolverFields." + i, null));
                }
            }
        }
        diagnostics.addAll(dataLoaders.unused());
        if (options.mode() != Mode.CLIENT) {
            for (int i = 0; i < options.asyncResolverFields().size(); i++) {
                if (!usedAsyncFields.contains(i)) {
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_ASYNC_RESOLVER_FIELD,
                            "The option asyncResolverFields." + i + " selects '" + options.asyncResolverFields().get(i)
                            + "', which matches no method of a resolver contract, so it changes nothing.", "asyncResolverFields." + i, null));
                }
            }
            for (int i = 0; i < options.dataFetcherResultFields().size(); i++) {
                if (!usedResultFields.contains(i) && selectsExistingField(options.dataFetcherResultFields().get(i))) {
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.INVALID_OPTION_VALUE,
                            "The option dataFetcherResultFields." + i + " selects '" + options.dataFetcherResultFields().get(i)
                            + "', a field that cannot carry a DataFetcherResult. " + SUPPORTED_RESULT_TARGETS,
                            "dataFetcherResultFields." + i, null));
                } else if (!usedResultFields.contains(i)) {
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_DATA_FETCHER_RESULT_FIELD,
                            "The option dataFetcherResultFields." + i + " selects '" + options.dataFetcherResultFields().get(i)
                            + "', which matches no field of the schema, so it changes nothing.",
                            "dataFetcherResultFields." + i, null));
                }
            }
        }
        if (options.mode() == Mode.CLIENT) {
            for (String key : new TreeSet<>(options.scalarWireForms().keySet())) {
                if (!reachedScalars.contains(key)) {
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_SCALAR_WIRE_FORM,
                            "The option scalarWireForms." + key + " names no custom scalar that an operation reaches, so it changes nothing.",
                            "scalarWireForms." + key, null));
                }
            }
        }
        for (String key : new TreeSet<>(options.typeMappings().keySet())) {
            int dot = key.indexOf('.');
            boolean known;
            if (dot < 0) {
                known = schema.types.containsKey(key) || BUILTIN.containsKey(key) || usedMappings.contains(key);
            } else {
                MergedType owner = schema.types.get(key.substring(0, dot));
                String field = key.substring(dot + 1);
                checkFieldMapping(key, owner, field);
                known = usedMappings.contains(key) || owner != null && (owner.fields.stream().anyMatch(it -> it.getName().equals(field))
                        || owner.inputFields.stream().anyMatch(it -> it.getName().equals(field)));
            }
            if (!known) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_TYPE_MAPPING,
                        "The option typeMappings." + key + " names no type or field of the schema, so it maps nothing.",
                        "typeMappings." + key, null));
            }
        }
        for (int i = 0; i < options.interfaceTypes().size(); i++) {
            String name = options.interfaceTypes().get(i);
            if (name.startsWith("@")) {
                if (schema.types.values().stream().noneMatch(it -> applies(it, name.substring(1)))) {
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_INTERFACE_TYPE,
                            "The option interfaceTypes." + i + " names the directive '" + name + "', which no object type of the schema applies.",
                            "interfaceTypes." + i, null));
                }
                continue;
            }
            MergedType type = schema.types.get(name);
            if (type == null || type.kind != Kind.OBJECT) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_INTERFACE_TYPE,
                        "The option interfaceTypes." + i + " names '" + name + "', which is not an object type of the schema.",
                        "interfaceTypes." + i, null));
            }
        }
        OpenInterfaceTypes.check(options, schema, diagnostics);
    }

    private static boolean applies(MergedType type, String directive) {
        return type.kind == Kind.OBJECT && type.directives.stream().anyMatch(applied -> applied.getName().equals(directive));
    }

    private void checkFieldMapping(String key, MergedType owner, String field) {
        if (owner == null) {
            return;
        }
        Type<?> type = null;
        Origin origin = null;
        for (FieldDefinition definition : owner.fields) {
            if (definition.getName().equals(field)) {
                type = definition.getType();
                origin = SchemaLoader.origin(definition);
            }
        }
        for (InputValueDefinition definition : owner.inputFields) {
            if (definition.getName().equals(field)) {
                type = definition.getType();
                origin = SchemaLoader.origin(definition);
            }
        }
        if (type == null) {
            return;
        }
        String target = baseName(type);
        MergedType targetType = schema.types.get(target);
        if (targetType != null && targetType.kind != Kind.SCALAR) {
            error(Diagnostic.FIELD_MAPPING_NOT_SCALAR, "The option typeMappings." + key + " maps the field '" + key + "' (" + origin
                    + "), whose type '" + target + "' is not a scalar. A GraphQL type has one Java type, so map the type with the"
                    + " option typeMappings." + target + " instead.", origin);
        }
    }

    private static String baseName(Type<?> type) {
        if (type instanceof NonNullType nonNull) {
            return baseName(nonNull.getType());
        } else if (type instanceof ListType list) {
            return baseName(list.getType());
        }
        return ((TypeName) type).getName();
    }

    private boolean warnMappedMembers(MergedType owner, Iterable<String> members) {
        boolean found = false;
        for (String member : members) {
            MergedType type = schema.types.get(member);
            if (type != null && type.kind != Kind.SCALAR && external(member)) {
                found = true;
                if (options.sealedAbstractTypes() != SealedAbstractTypes.AUTO) {
                    continue;
                }
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.MAPPED_MEMBER, "The "
                        + owner.kind.name().toLowerCase(Locale.ROOT) + " '" + owner.name + "' (" + owner.origin + ") has the member '"
                        + member + "', which typeMappings." + member + " maps to the external class " + mapping(member)
                        + ". That class cannot implement a generated type, so '" + owner.name + "' is generated as a plain interface,"
                        + " not a sealed one, and the application registers the class as a member itself.",
                        "typeMappings." + member, owner.origin));
            }
        }
        return found;
    }

    // a mapped interface is not generated, so a directive of its fields that directiveAnnotations maps is applied nowhere
    private void warnMappedInterfaceDirectives(MergedType type) {
        if (!external(type.name)) {
            return;
        }
        for (FieldDefinition field : type.fields) {
            for (graphql.language.Directive directive : field.getDirectives()) {
                if (options.directiveAnnotations().containsKey(directive.getName())) {
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.MAPPED_INTERFACE_DIRECTIVE, "The interface '"
                            + type.name + "' (" + type.origin + ") is mapped to an external class, so the generator does not emit it, and the"
                            + " annotation that directiveAnnotations." + directive.getName() + " maps for @" + directive.getName()
                            + " on the field '" + type.name + "." + field.getName() + "' is applied nowhere. Declare the annotation on the"
                            + " mapped class.", "typeMappings." + type.name, type.origin));
                }
            }
        }
    }

    private void warnRootOperationMembers(MergedType owner) {
        if (!names.containsKey(owner.name)) {
            return;
        }
        Iterable<String> members = owner.kind == Kind.INTERFACE ? implementers.getOrDefault(owner.name, List.of()) : owner.members;
        for (String member : members) {
            MergedType type = schema.types.get(member);
            if (type != null && isRoot(type)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.ROOT_OPERATION_MEMBER, "The "
                        + owner.kind.name().toLowerCase(Locale.ROOT) + " '" + owner.name + "' (" + owner.origin
                        + ") has the root operation type '" + member + "' as a member, but that type has no generated model, so the"
                        + " generator cannot represent this relationship. Implement the generated interface on the root class if it should be a"
                        + " member.", null, owner.origin));
            }
        }
    }

    private void resolveRoots() {
        schema.roots.forEach((operation, root) -> {
            MergedType type = schema.types.get(root.typeName());
            if (type == null || type.kind != Kind.OBJECT) {
                error(Diagnostic.UNKNOWN_TYPE, "The " + operation.name().toLowerCase(Locale.ROOT) + " root type '" + root.typeName()
                        + "' at " + root.origin() + " is not an object type of the schema files.", root.origin());
            } else {
                rootTypes.putIfAbsent(root.typeName(), operation);
            }
        });
    }

    private void nameTypes() {
        String typePackage = options.effectiveTypePackage();
        for (MergedType type : schema.types.values()) {
            boolean generated;
            if (type.kind == Kind.SCALAR) {
                generated = external(type.name) && !BUILTIN.containsKey(type.name);
            } else {
                generated = !isRoot(type) && !external(type.name);
            }
            if (generated) {
                String simple = options.clientStyle() == ClientStyle.APOLLO_LEGACY ? capitalized(type.name) : type.name;
                names.put(type.name, new Names(type.name, typePackage, options.typeNamePrefix() + simple + options.typeNameSuffix()));
            }
        }
    }

    private static String capitalized(String name) {
        int first = name.codePointAt(0);
        return new StringBuilder().appendCodePoint(Character.toUpperCase(first)).append(name, Character.charCount(first), name.length())
                .toString();
    }

    private void relate() {
        for (MergedType type : schema.types.values()) {
            if (type.kind == Kind.UNION) {
                for (String member : type.members) {
                    MergedType target = schema.types.get(member);
                    if (target == null) {
                        error(Diagnostic.UNKNOWN_TYPE, "The union '" + type.name + "' (" + type.origin + ") lists the member '" + member
                                + "', which is not defined in the schema files.", type.origin);
                    } else if (target.kind != Kind.OBJECT) {
                        error(Diagnostic.INVALID_UNION_MEMBER, "The union '" + type.name + "' (" + type.origin + ") lists the member '"
                                + member + "', which is " + article(target.kind) + ", not an object type. A union has object types as members.",
                                type.origin);
                    }
                    unionsOf.computeIfAbsent(member, key -> new ArrayList<>()).add(type.name);
                }
            } else if (type.kind == Kind.OBJECT || type.kind == Kind.INTERFACE) {
                for (String implemented : type.implemented) {
                    MergedType target = schema.types.get(implemented);
                    if (target == null) {
                        error(Diagnostic.UNKNOWN_TYPE, "The type '" + type.name + "' (" + type.origin + ") implements '" + implemented
                                + "', which is not defined in the schema files.", type.origin);
                    } else if (target.kind != Kind.INTERFACE) {
                        error(Diagnostic.INVALID_IMPLEMENTS, "The " + type.kind.name().toLowerCase(Locale.ROOT) + " type '" + type.name
                                + "' (" + type.origin + ") implements '" + implemented + "', which is " + article(target.kind)
                                + ", not an interface. Only an interface can be implemented.", type.origin);
                    }
                }
                for (String implemented : directlyImplemented(type)) {
                    implementers.computeIfAbsent(implemented, key -> new ArrayList<>()).add(type.name);
                }
            }
        }
    }

    /**
     * The interfaces that the type lists, without those that another listed interface already implements, directly or through
     * other interfaces. A type that reaches an interface through two paths lists both for the schema, but it must extend only
     * the nearest one, or a class that implements it inherits the same members twice. Only a generated interface implies another:
     * an interface that a type mapping points at a hand-written class is not extended by the generated code, so it removes nothing.
     */
    private List<String> directlyImplemented(MergedType type) {
        List<String> direct = new ArrayList<>();
        for (String candidate : type.implemented) {
            boolean implied = false;
            for (String other : type.implemented) {
                if (!other.equals(candidate) && implementsTransitively(other, candidate, new HashSet<>())) {
                    implied = true;
                    break;
                }
            }
            if (!implied) {
                direct.add(candidate);
            }
        }
        return direct;
    }

    private boolean implementsTransitively(String type, String target, Set<String> seen) {
        MergedType merged = schema.types.get(type);
        if (merged == null || names.get(type) == null || !seen.add(type)) {
            return false;
        }
        for (String parent : merged.implemented) {
            if (parent.equals(target) || implementsTransitively(parent, target, seen)) {
                return true;
            }
        }
        return false;
    }

    private static String article(Kind kind) {
        return switch (kind) {
            case OBJECT -> "an object type";
            case INTERFACE -> "an interface type";
            case UNION -> "a union type";
            case ENUM -> "an enum type";
            case INPUT -> "an input type";
            case SCALAR -> "a scalar";
        };
    }

    private List<Names> generatedNames(Iterable<String> typeNames) {
        List<Names> found = new ArrayList<>();
        for (String name : typeNames) {
            Names generated = names.get(name);
            if (generated != null && schema.types.get(name).kind != Kind.SCALAR) {
                found.add(generated);
            }
        }
        return found;
    }

    private void scalar(MergedType type, List<ScalarType> scalars) {
        if (BUILTIN.containsKey(type.name)) {
            return;
        }
        if (!external(type.name)) {
            error(Diagnostic.UNMAPPED_SCALAR, "The custom scalar '" + type.name + "' (" + type.origin + ") has no Java class. Map it with the"
                    + " option typeMappings." + type.name + ", for example typeMappings." + type.name
                    + "=java.time.LocalDate. The generator never falls back to String.", type.origin);
            return;
        }
        String className = mapping(type.name);
        if (OBJECT.equals(className) && options.mode() == Mode.CLIENT && options.unmappedScalars() == UnmappedScalars.OBJECT
                && options.typeMappings().get(type.name) == null && inherited.get(type.name) == null) {
            diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNMAPPED_SCALAR_OBJECT, "The custom scalar '" + type.name
                    + "' (" + type.origin + ") has no Java class, so it is java.lang.Object: its value is whatever Micronaut Serialization reads"
                    + " for the JSON token. Map it with the option typeMappings." + type.name + " to read it as a class.", null, type.origin));
        }
        reachedScalars.add(type.name);
        checkWireForm(type, className);
        ScalarWireForm wire = wireForm(type.name, className);
        Names scalarNames = names.get(type.name);
        if (wire != null || options.scalarCodecs().containsKey(type.name)) {
            unit(scalarNames.packageName(), scalarNames.simpleName() + ScalarType.CODEC_SUFFIX, "wire codec of the scalar " + type.name, type.origin);
        }
        scalars.add(new ScalarType(scalarNames, text.docs(type.base, description(type), type.directives), className, wire,
                options.scalarCodecs().get(type.name), text.directives(type.directives), type.origin));
    }

    private static Description description(MergedType type) {
        return switch (type.kind) {
            case OBJECT -> ((ObjectTypeDefinition) type.base).getDescription();
            case INTERFACE -> ((InterfaceTypeDefinition) type.base).getDescription();
            case UNION -> ((UnionTypeDefinition) type.base).getDescription();
            case ENUM -> ((EnumTypeDefinition) type.base).getDescription();
            case INPUT -> ((InputObjectTypeDefinition) type.base).getDescription();
            case SCALAR -> ((ScalarTypeDefinition) type.base).getDescription();
        };
    }

    private void enumType(MergedType type, List<EnumType> enums) {
        if (!names.containsKey(type.name)) {
            return;
        }
        checkLegacyBuilder("enum type", type);
        List<EnumValue> values = new ArrayList<>(type.values.size());
        for (EnumValueDefinition value : type.values) {
            Origin origin = SchemaLoader.origin(value);
            String constant = EnumConstants.of(this, options, type.name, type.values, value.getName(), origin);
            values.add(new EnumValue(value.getName(), constant, text.docs(value, value.getDescription(), value.getDirectives()),
                    text.directives(value.getDirectives()), origin));
        }
        checkIdentifierCollisions("enum values", type.name, values.stream().map(EnumValue::sdlName).toList(),
                values.stream().map(EnumValue::name).toList(), type.origin);
        register(type, "enum type");
        enums.add(new EnumType(names.get(type.name), text.docs(type.base, description(type), type.directives), values,
                text.directives(type.directives), type.origin));
    }

    private void checkLegacyBuilder(String kind, MergedType type) {
        if (options.mode() == Mode.CLIENT && options.clientStyle() == ClientStyle.APOLLO_LEGACY
                && "Builder".equals(names.get(type.name).simpleName())) {
            error(Diagnostic.CLIENT_NAME_COLLISION, "The " + kind + " '" + type.name + "' (" + type.origin + ") generates the class Builder,"
                    + " which the nested Builder of every input record and request class hides. Rename the type in the schema.", type.origin);
        }
    }

    private void inputType(MergedType type, List<InputType> inputs) {
        if (!names.containsKey(type.name)) {
            return;
        }
        List<InputField> fields = new ArrayList<>(type.inputFields.size());
        if (options.mode() == Mode.CLIENT) {
            checkClientNames("fields", type.name, type.inputFields.stream().map(InputValueDefinition::getName).toList(), type.origin);
        }
        checkLegacyBuilder("input type", type);
        for (InputValueDefinition field : type.inputFields) {
            Origin origin = SchemaLoader.origin(field);
            String identifier = checkField("field", type.name, field.getName(), origin);
            TypeRef fieldType = ref(field.getType(), type.name + "." + field.getName(), "field", origin);
            fields.add(new InputField(field.getName(), identifier, fieldType, NodeText.value(field.getDefaultValue()),
                    Presence.of(fieldType, field.getDefaultValue() != null), omission(type.name, field.getName(), fieldType), text.docs(field, field.getDescription(), field.getDirectives()),
                    text.directives(field.getDirectives()), origin));
        }
        checkIdentifierCollisions("input fields", type.name, fields.stream().map(InputField::sdlName).toList(),
                fields.stream().map(InputField::name).toList(), type.origin);
        if (options.mode() == Mode.CLIENT) {
            Map<String, Presence> positions = fields.stream().collect(Collectors.toMap(f -> ClientIdentifiers.of(f.name()), InputField::presence, (a, b) -> a, TreeMap::new));
            // a record with a component named builder gets no builder, so its setters cannot clash
            if (!positions.containsKey("builder")) {
                checkLegacySetters("fields", type.name, positions, type.origin);
            }
        }
        register(type, "input type");
        checkWidth(type, fields);
        inputs.add(new InputType(names.get(type.name), text.docs(type.base, description(type), type.directives), fields,
                text.directives(type.directives), type.origin));
    }

    private boolean omission(String type, String field, TypeRef fieldType) {
        if (options.mode() != Mode.SERVER || options.inputOmission() != InputOmission.ARGUMENT_VALUE || !fieldType.isNullable()) {
            return false;
        }
        if (options.omissionFields().isEmpty()) {
            return true;
        }
        boolean selected = false;
        for (int i = 0; i < options.omissionFields().size(); i++) {
            if (OmissionSelector.matches(options.omissionFields().get(i), type, field)) {
                usedOmissionFields.add(i);
                selected = true;
            }
        }
        return selected;
    }

    private void checkWidth(MergedType type, List<InputField> fields) {
        boolean kotlinDataClass = options.mode() == Mode.SERVER && options.language() == Language.KOTLIN && !fields.isEmpty();
        int slots = 0;
        for (InputField field : fields) {
            if (kotlinDataClass) {
                slots += field.omission() ? 1 : KotlinJvmTypes.positionSlots(field.type());
            } else {
                boolean primitive = options.mode() == Mode.SERVER || field.presence() == Presence.REQUIRED;
                slots += primitive && field.type() instanceof TypeRef.Builtin builtin && !builtin.nullable()
                        && builtin.scalar() == BuiltinScalar.FLOAT ? 2 : 1;
            }
        }
        int methodSlots = kotlinDataClass ? slots + defaultMaskCount(fields.size()) + 2 : slots;
        int maximum = kotlinDataClass ? MAX_KOTLIN_DEFAULT_METHOD_SLOTS : MAX_CONSTRUCTOR_SLOTS;
        if (methodSlots > maximum) {
            String message = kotlinDataClass
                    ? "The Kotlin input type '" + type.name + "' (" + type.origin + ") has " + fields.size()
                            + " data-class fields and its generated copy$default method takes " + methodSlots
                            + " JVM parameter slots, exceeding the limit of " + maximum
                            + " (including default masks, receiver and marker parameters). Split the input type"
                    : "The input type '" + type.name + "' (" + type.origin + ") has " + fields.size() + " fields that take "
                            + slots + " parameter slots, and a constructor takes at most " + maximum
                            + " (a non-null Float takes two). Split the input type";
            error(Diagnostic.INPUT_TOO_WIDE, message + ", or map it to a hand-written class with the option typeMappings." + type.name + ".",
                    type.origin);
        }
    }

    private void checkModelWidth(MergedType type, List<Field> fields) {
        boolean groovy = options.language() == Language.GROOVY;
        boolean bean = options.modelStyle() != ModelStyle.RECORD;
        if (bean && !groovy && options.beanConstructor() != BeanConstructor.ALL_ARGS) {
            return;
        }
        boolean kotlin = options.language() == Language.KOTLIN;
        // a Kotlin bean has a secondary constructor and no copy method, so only its parameter slots count
        boolean kotlinRecord = kotlin && !bean;
        int slots = 0;
        int components = 0;
        for (Field field : fields) {
            if (field.arguments().isEmpty()) {
                components++;
                if (field.result() != ResultShape.NONE) {
                    slots++;
                } else if (kotlin) {
                    slots += KotlinJvmTypes.positionSlots(field.type());
                } else {
                    boolean primitive = primitive(field);
                    slots += primitive && ((TypeRef.Builtin) field.type()).scalar() == BuiltinScalar.FLOAT ? 2 : 1;
                }
            }
        }
        int methodSlots = kotlinRecord && components > 0 ? slots + defaultMaskCount(components) + 2 : slots;
        int maximum = kotlinRecord ? MAX_KOTLIN_DEFAULT_METHOD_SLOTS : MAX_CONSTRUCTOR_SLOTS;
        if (methodSlots > maximum) {
            String message = kotlinRecord
                    ? "The Kotlin object type '" + type.name + "' (" + type.origin + ") has " + components
                            + " model components and its generated copy$default method takes " + methodSlots
                            + " JVM parameter slots, exceeding the limit of " + maximum
                            + " (including default masks, receiver and marker parameters)"
                    : "The object type '" + type.name + "' (" + type.origin + ") has " + components
                            + " model components that take " + slots + " JVM parameter slots, and its generated model constructor takes at most "
                            + maximum + " (a primitive double takes two)";
            error(Diagnostic.MODEL_TOO_WIDE, message + ". Split the type into smaller ones, or map it to a hand-written class"
                    + " with the option typeMappings." + type.name + ".", type.origin);
        }
    }

    private static int defaultMaskCount(int components) {
        return (components + 31) / 32;
    }

    private void objectType(MergedType type, List<ModelType> models, List<AbstractType> abstractTypes) {
        Names generated = names.get(type.name);
        if (generated == null) {
            return;
        }
        List<Field> fields = components(type, fields(type));
        List<Names> implemented = generatedNames(directlyImplemented(type));
        Docs docs = text.docs(type.base, description(type), type.directives);
        List<AppliedDirective> directives = text.directives(type.directives);
        if (selectedObjects.contains(type.name)) {
            register(type, "object type");
            abstractTypes.add(new AbstractType(AbstractType.Kind.OBJECT, generated, docs, fields, implemented, List.of(), false,
                    directives, type.origin));
        } else {
            register(type, "object type");
            fields = withResults(type, fields);
            checkModelWidth(type, fields);
            models.add(new ModelType(generated, docs, fields, generatedNames(unionsOf.getOrDefault(type.name, List.of())), implemented,
                    directives, type.origin));
        }
    }

    private void interfaceType(MergedType type, List<AbstractType> abstractTypes) {
        Names generated = names.get(type.name);
        if (generated == null) {
            warnMappedInterfaceDirectives(type);
            return;
        }
        List<String> implementing = implementers.getOrDefault(type.name, List.of());
        List<Names> members = generatedNames(implementing);
        warnMappedMembers(type, implementing);
        register(type, "interface type");
        abstractTypes.add(new AbstractType(AbstractType.Kind.INTERFACE, generated,
                text.docs(type.base, description(type), type.directives), components(type, fields(type)), generatedNames(directlyImplemented(type)), members,
                !options.openInterfaceTypes().contains(type.name) && sealed(members, implementing.size()), text.directives(type.directives), type.origin));
    }

    private void unionType(MergedType type, List<AbstractType> abstractTypes) {
        Names generated = names.get(type.name);
        if (generated == null) {
            return;
        }
        List<Names> members = generatedNames(type.members);
        boolean mappedMember = warnMappedMembers(type, type.members);
        boolean selectedMember = warnSelectedMembers(type, mappedMember);
        register(type, "union type");
        abstractTypes.add(new AbstractType(AbstractType.Kind.UNION, generated,
                text.docs(type.base, description(type), type.directives), List.of(), List.of(), members,
                !selectedMember && sealed(members, type.members.size()), text.directives(type.directives), type.origin));
    }

    private boolean sealed(List<Names> members, int declared) {
        return options.sealedAbstractTypes() == SealedAbstractTypes.AUTO && !members.isEmpty() && members.size() == declared;
    }

    private boolean warnSelectedMembers(MergedType union, boolean reported) {
        boolean found = false;
        for (String member : union.members) {
            if (selectedObjects.contains(member) && names.containsKey(member)) {
                found = true;
                if (!reported && options.sealedAbstractTypes() == SealedAbstractTypes.AUTO) {
                    reported = true;
                    diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.SELECTED_MEMBER, "The union '" + union.name
                            + "' (" + union.origin + ") has the member '" + member + "', which the option interfaceTypes generates as an"
                            + " interface. An interface cannot implement the union, so '" + union.name + "' is generated as a plain"
                            + " interface, not a sealed one, and a class that implements '" + member + "' implements the union itself.",
                            "interfaceTypes", union.origin));
                }
            }
        }
        return found;
    }

    private List<Field> fields(MergedType owner) {
        boolean isInterface = owner.kind == Kind.INTERFACE;
        if (isInterface) {
            List<Field> known = interfaceFields.get(owner.name);
            if (known != null) {
                return known;
            }
            resolving.add(owner.name);
        }
        List<Field> fields = new ArrayList<>(owner.fields.size());
        for (FieldDefinition field : owner.fields) {
            fields.add(field(owner.name, field));
        }
        checkIdentifierCollisions("fields", owner.name, fields.stream().map(Field::sdlName).toList(),
                fields.stream().map(Field::name).toList(), owner.origin);
        List<Field> result = implementing(owner, fields);
        if (isInterface) {
            resolving.remove(owner.name);
            interfaceFields.put(owner.name, result);
        }
        return result;
    }

    private List<Field> implementing(MergedType owner, List<Field> fields) {
        List<MergedType> parents = new ArrayList<>();
        for (String name : owner.implemented) {
            MergedType parent = schema.types.get(name);
            if (parent != null && parent.kind == Kind.INTERFACE && names.containsKey(name) && !resolving.contains(name)) {
                parents.add(parent);
            }
        }
        if (parents.isEmpty()) {
            return fields;
        }
        Map<String, FieldDefinition> ownerDefinitions = fieldDefinitions(owner);
        Map<String, Map<String, FieldDefinition>> parentDefinitions = new HashMap<>();
        for (MergedType parent : parents) {
            parentDefinitions.put(parent.name, fieldDefinitions(parent));
        }
        List<Field> result = new ArrayList<>(fields.size());
        for (Field field : fields) {
            boolean hasArguments = !field.arguments().isEmpty();
            if (!hasArguments && !modelAccessor(owner, field, ownerDefinitions)) {
                result.add(field);
                continue;
            }
            List<Declared> declared = new ArrayList<>();
            for (MergedType parent : parents) {
                for (Field inherited : fields(parent)) {
                    if (inherited.sdlName().equals(field.sdlName())
                            && modelAccessor(parent, inherited, parentDefinitions.get(parent.name))) {
                        declared.add(new Declared(parent.name, inherited));
                    }
                }
            }
            if (hasArguments) {
                if (!declared.isEmpty()) {
                    Declared declaration = declared.get(0);
                    String arguments = String.join(", ", field.arguments().stream().map(Argument::sdlName).toList());
                    error(Diagnostic.INTERFACE_FIELD_CONFLICT, "The field '" + owner.name + "." + field.sdlName() + "' ("
                            + field.origin() + ") has arguments [" + arguments + "], so it cannot provide the no-argument accessor "
                            + "declared by the interface field '" + declaration.owner() + "." + field.sdlName() + "'.", field.origin());
                }
                result.add(field);
                continue;
            }
            result.add(declared.isEmpty() ? field : implementing(owner, field, declared, ownerDefinitions));
        }
        return result;
    }

    private Field implementing(MergedType owner, Field field, List<Declared> declared, Map<String, FieldDefinition> ownerDefinitions) {
        String coordinate = owner.name + "." + field.sdlName();
        Declared first = declared.get(0);
        for (int i = 0; i < declared.size(); i++) {
            Declared left = declared.get(i);
            for (int j = i + 1; j < declared.size(); j++) {
                Declared right = declared.get(j);
                if (incompatibleKotlinParents(left.field(), right.field())) {
                    error(Diagnostic.INTERFACE_FIELD_CONFLICT, "The interface fields '" + left.owner() + "." + field.sdlName()
                            + "' and '" + right.owner() + "." + field.sdlName() + "' emit incompatible Kotlin return types '"
                            + accessorType(left.field()) + "' and '" + accessorType(right.field())
                            + "'. No Kotlin return type can satisfy both declarations.", field.origin());
                    return field;
                }
                if (listShapeConflict(left.field().type(), right.field().type())) {
                    error(Diagnostic.INTERFACE_FIELD_CONFLICT, "The field '" + coordinate + "' (" + field.origin()
                            + ") implements the field '" + left.owner() + "." + field.sdlName() + "' and the field '" + right.owner()
                            + "." + field.sdlName() + "', which differ in a list element type. No single Java generic list type implements"
                            + " both. Give the two interface fields the same list element type.", field.origin());
                    return field;
                }
            }
        }
        boolean objectCovariance = compositeField(field.sdlName(), ownerDefinitions);
        TypeRef type = widen(field.type(), first.field().type(), false, objectCovariance);
        for (Declared declaration : declared) {
            if (listShapeConflict(type, declaration.field().type())) {
                String mapping = mappingOption(owner.name, field.sdlName());
                if (mapping == null) {
                    mapping = mappingOption(declaration.owner(), field.sdlName());
                }
                String advice = mapping == null ? "The emitted list element types must match."
                        : "The option '" + mapping + "' must map the fields to compatible list element types.";
                error(Diagnostic.INTERFACE_FIELD_CONFLICT, "The field '" + coordinate + "' (" + field.origin() + ") emits list element type '"
                        + leafName(type) + "', which differs from the interface field '" + declaration.owner() + "." + field.sdlName()
                        + "' emitted as '" + leafName(declaration.field().type()) + "'. Java generic lists are invariant. " + advice,
                        field.origin());
                return field;
            }
        }
        if (type != field.type()) {
            diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.NARROWED_LIST_FIELD, "The field '" + coordinate + "' ("
                    + field.origin() + ") narrows the list element type '" + leafName(first.field().type()) + "' of the field '"
                    + first.owner() + "." + field.sdlName() + "' to '" + leafName(field.type()) + "'. Java generics are invariant, so"
                    + " the generated type keeps the list of the interface, with the element type '" + leafName(first.field().type())
                    + "'; the schema still returns the narrower objects.", null, field.origin()));
        }
        boolean boxed = declared.stream().anyMatch(it -> it.field().boxed()
                || (it.field().type() instanceof TypeRef.Builtin builtin && builtin.nullable())
                || mappedSupertype(field.type(), it.field().type()));
        boolean primitiveCapable = type instanceof TypeRef.Builtin builtin && !builtin.nullable() && isPrimitiveScalar(builtin);
        Field implementation = new Field(field.sdlName(), field.name(), type, boxed && primitiveCapable, field.arguments(), field.docs(),
                field.directives(), field.origin());
        for (Declared declaration : declared) {
            if (accessorReturnConflict(implementation, declaration.field())) {
                String mapping = mappingOption(owner.name, field.sdlName());
                if (mapping == null) {
                    mapping = mappingOption(declaration.owner(), field.sdlName());
                }
                String advice = mapping == null ? "The emitted return types must be compatible."
                        : "The option '" + mapping + "' must map the fields to compatible types.";
                error(Diagnostic.INTERFACE_FIELD_CONFLICT, "The field '" + coordinate + "' (" + field.origin() + ") emits '"
                        + accessorType(implementation) + "', which is not compatible with the interface field '"
                        + declaration.owner() + "." + field.sdlName() + "' emitted as '" + accessorType(declaration.field())
                        + "'. " + advice, field.origin());
                return field;
            }
        }
        return implementation;
    }

    private static boolean primitive(Field field) {
        return field.type() instanceof TypeRef.Builtin builtin && !builtin.nullable() && isPrimitiveScalar(builtin) && !field.boxed();
    }

    private boolean incompatibleKotlinParents(Field left, Field right) {
        if (options.language() != Language.KOTLIN || !directAccessorType(left.type()) || !directAccessorType(right.type())) {
            return false;
        }
        String leftType = kotlinType(left.type());
        String rightType = kotlinType(right.type());
        if (leftType.equals(rightType)) {
            return false;
        }
        Class<?> leftClass = platformClass(javaPlatformType(leftType));
        Class<?> rightClass = platformClass(javaPlatformType(rightType));
        if (leftClass == null || rightClass == null
                || leftClass.isAssignableFrom(rightClass) || rightClass.isAssignableFrom(leftClass)) {
            return false;
        }
        return Modifier.isFinal(leftClass.getModifiers()) || Modifier.isFinal(rightClass.getModifiers())
                || !leftClass.isInterface() && !rightClass.isInterface();
    }

    private static boolean isPrimitiveScalar(TypeRef.Builtin builtin) {
        return builtin.scalar() == BuiltinScalar.INT || builtin.scalar() == BuiltinScalar.FLOAT || builtin.scalar() == BuiltinScalar.BOOLEAN;
    }

    private boolean mappedSupertype(TypeRef implementing, TypeRef declared) {
        if (!(implementing instanceof TypeRef.Builtin builtin && !builtin.nullable() && isPrimitiveScalar(builtin))
                || !(declared instanceof TypeRef.Mapped mapped)) {
            return false;
        }
        return options.language() == Language.KOTLIN
                ? compatibleKotlinType(kotlinType(implementing), kotlinType(declared))
                : compatiblePlatformType(emittedJavaClass(implementing), mapped.className());
    }

    private boolean modelAccessor(MergedType owner, Field field, Map<String, FieldDefinition> definitions) {
        if (!field.arguments().isEmpty()) {
            return false;
        }
        if (options.mode() == Mode.CLIENT) {
            return true;
        }
        FieldDefinition definition = definitions.get(field.sdlName());
        return !ownsResolver(owner, definition) && !inheritsResolver(owner, field.sdlName());
    }

    private boolean compositeField(String fieldName, Map<String, FieldDefinition> definitions) {
        FieldDefinition definition = definitions.get(fieldName);
        if (definition == null) {
            return false;
        }
        Type<?> type = definition.getType();
        while (type instanceof NonNullType nonNull) {
            type = nonNull.getType();
        }
        while (type instanceof ListType list) {
            type = list.getType();
            while (type instanceof NonNullType nonNull) {
                type = nonNull.getType();
            }
        }
        String name = ((TypeName) type).getName();
        MergedType target = schema.types.get(name);
        return target != null && (target.kind == Kind.OBJECT || target.kind == Kind.INTERFACE || target.kind == Kind.UNION);
    }

    private static Map<String, FieldDefinition> fieldDefinitions(MergedType owner) {
        Map<String, FieldDefinition> definitions = new HashMap<>();
        for (FieldDefinition definition : owner.fields) {
            definitions.put(definition.getName(), definition);
        }
        return definitions;
    }

    private boolean ownsResolver(MergedType owner, FieldDefinition definition) {
        return definition != null && options.typeContracts() != TypeContracts.NONE
                && (owner.kind == Kind.OBJECT || options.interfaceContracts()) && resolves(owner.name, definition)
                && !keptForInterfaceAccessor(owner, definition);
    }

    // without interface contracts an interface keeps its accessor, so an implementing type keeps the matching component
    private boolean keptForInterfaceAccessor(MergedType owner, FieldDefinition definition) {
        return owner.kind == Kind.OBJECT && !options.interfaceContracts() && definition.getInputValueDefinitions().isEmpty()
                && interfaceAccessor(owner, definition.getName());
    }

    private boolean interfaceAccessor(MergedType owner, String field) {
        for (String name : owner.implemented) {
            MergedType parent = schema.types.get(name);
            if (parent == null || parent.kind != Kind.INTERFACE || !names.containsKey(parent.name)) {
                continue;
            }
            for (FieldDefinition declared : parent.fields) {
                if (declared.getName().equals(field) && declared.getInputValueDefinitions().isEmpty()) {
                    return true;
                }
            }
            if (interfaceAccessor(parent, field)) {
                return true;
            }
        }
        return false;
    }

    private boolean inheritsResolver(MergedType owner, String fieldName) {
        return owner.kind == Kind.OBJECT && options.typeContracts() != TypeContracts.NONE && options.interfaceContracts()
                && inheritedResolver(owner, fieldName);
    }

    private boolean accessorReturnConflict(Field implementation, Field declared) {
        TypeRef actual = implementation.type();
        TypeRef expected = declared.type();
        if (actual instanceof TypeRef.ListOf || expected instanceof TypeRef.ListOf) {
            return false;
        }
        if (!(directAccessorType(actual) && directAccessorType(expected))) {
            return false;
        }
        if (options.language() == Language.KOTLIN) {
            if (actual.isNullable() && !expected.isNullable()) {
                return true;
            }
            return !compatibleKotlinType(kotlinType(actual), kotlinType(expected));
        }
        return !compatibleJavaType(javaAccessorType(implementation), javaAccessorType(declared));
    }

    private static boolean directAccessorType(TypeRef type) {
        return type instanceof TypeRef.Builtin || type instanceof TypeRef.Mapped;
    }

    private static boolean compatibleJavaType(String actual, String expected) {
        if (actual.equals(expected)) {
            return true;
        }
        if (primitiveType(actual) || primitiveType(expected)) {
            return false;
        }
        return compatiblePlatformType(actual, expected);
    }

    private static boolean compatibleKotlinType(String actual, String expected) {
        return compatiblePlatformType(javaPlatformType(actual), javaPlatformType(expected), true);
    }

    // Resolve only platform classes, without initialization; application mappings remain unknown and keep possible covariance.
    private static boolean compatiblePlatformType(String actual, String expected) {
        return compatiblePlatformType(actual, expected, false);
    }

    private static boolean compatiblePlatformType(String actual, String expected, boolean unknownCompatible) {
        if (actual.equals(expected) || actual.indexOf('.') < 0 || expected.indexOf('.') < 0) {
            return true;
        }
        Class<?> actualClass = platformClass(actual);
        Class<?> expectedClass = platformClass(expected);
        if (actualClass != null && expectedClass != null) {
            return expectedClass.isAssignableFrom(actualClass);
        }
        if (unknownCompatible) {
            return true;
        }
        if (actualClass != null) {
            return false;
        }
        return expectedClass == null || !Modifier.isFinal(expectedClass.getModifiers());
    }

    private static Class<?> platformClass(String className) {
        try {
            return Class.forName(className, false, ClassLoader.getPlatformClassLoader());
        } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
            return null;
        }
    }

    private String accessorType(Field field) {
        if (options.language() == Language.KOTLIN) {
            return kotlinType(field.type()) + (field.type().isNullable() ? "?" : "");
        }
        return javaAccessorType(field);
    }

    private static String javaAccessorType(Field field) {
        if (field.type() instanceof TypeRef.Builtin builtin && !builtin.nullable() && !field.boxed() && isPrimitiveScalar(builtin)) {
            return switch (builtin.scalar()) {
                case INT -> "int";
                case FLOAT -> "double";
                case BOOLEAN -> "boolean";
                default -> emittedJavaClass(field.type());
            };
        }
        return emittedJavaClass(field.type());
    }

    private static boolean primitiveType(String type) {
        return type.equals("int") || type.equals("double") || type.equals("boolean");
    }

    private static String kotlinType(TypeRef type) {
        if (type instanceof TypeRef.Builtin builtin) {
            return switch (builtin.scalar()) {
                case ID, STRING -> "kotlin.String";
                case INT -> "kotlin.Int";
                case FLOAT -> "kotlin.Double";
                case BOOLEAN -> "kotlin.Boolean";
            };
        }
        String className = ((TypeRef.Mapped) type).className();
        return switch (className) {
            case "java.lang.String" -> "kotlin.String";
            case "java.lang.Integer" -> "kotlin.Int";
            case "java.lang.Long" -> "kotlin.Long";
            case "java.lang.Short" -> "kotlin.Short";
            case "java.lang.Byte" -> "kotlin.Byte";
            case "java.lang.Double" -> "kotlin.Double";
            case "java.lang.Float" -> "kotlin.Float";
            case "java.lang.Boolean" -> "kotlin.Boolean";
            case "java.lang.Character" -> "kotlin.Char";
            case "java.lang.Number" -> "kotlin.Number";
            case "java.lang.Object" -> "kotlin.Any";
            case "java.lang.CharSequence" -> "kotlin.CharSequence";
            default -> className;
        };
    }

    private static String javaPlatformType(String kotlinType) {
        return switch (kotlinType) {
            case "kotlin.String" -> "java.lang.String";
            case "kotlin.Int" -> "java.lang.Integer";
            case "kotlin.Long" -> "java.lang.Long";
            case "kotlin.Short" -> "java.lang.Short";
            case "kotlin.Byte" -> "java.lang.Byte";
            case "kotlin.Double" -> "java.lang.Double";
            case "kotlin.Float" -> "java.lang.Float";
            case "kotlin.Boolean" -> "java.lang.Boolean";
            case "kotlin.Char" -> "java.lang.Character";
            case "kotlin.Number" -> "java.lang.Number";
            case "kotlin.Any" -> "java.lang.Object";
            case "kotlin.CharSequence" -> "java.lang.CharSequence";
            case "kotlin.Comparable" -> "java.lang.Comparable";
            default -> kotlinType;
        };
    }

    private static String emittedJavaClass(TypeRef type) {
        if (type instanceof TypeRef.Builtin builtin) {
            return switch (builtin.scalar()) {
                case ID, STRING -> "java.lang.String";
                case INT -> "java.lang.Integer";
                case FLOAT -> "java.lang.Double";
                case BOOLEAN -> "java.lang.Boolean";
            };
        } else if (type instanceof TypeRef.Mapped mapped) {
            return mapped.className();
        }
        Names names = ((TypeRef.Reference) type).target();
        return names.packageName().isEmpty() ? names.simpleName() : names.packageName() + "." + names.simpleName();
    }

    private String mappingOption(String owner, String fieldName) {
        String coordinate = owner + "." + fieldName;
        if (options.typeMappings().containsKey(coordinate)) {
            return "typeMappings." + coordinate;
        }
        MergedType type = schema.types.get(owner);
        if (type == null) {
            return null;
        }
        for (FieldDefinition definition : type.fields) {
            if (definition.getName().equals(fieldName)) {
                String name = baseName(definition.getType());
                return options.typeMappings().containsKey(name) ? "typeMappings." + name : null;
            }
        }
        return null;
    }

    private static TypeRef widen(TypeRef own, TypeRef declared, boolean inList, boolean objectCovariance) {
        if (own instanceof TypeRef.ListOf ownList && declared instanceof TypeRef.ListOf declaredList) {
            TypeRef element = widen(ownList.element(), declaredList.element(), true, objectCovariance);
            return element == ownList.element() ? own : new TypeRef.ListOf(element, ownList.nullable());
        }
        if (!inList || own instanceof TypeRef.ListOf || declared instanceof TypeRef.ListOf || emittedJavaClass(own).equals(emittedJavaClass(declared))) {
            return own;
        }
        if (!objectCovariance) {
            return own;
        }
        boolean nullable = own.isNullable();
        if (declared instanceof TypeRef.Reference reference) {
            return new TypeRef.Reference(reference.target(), nullable);
        } else if (declared instanceof TypeRef.Mapped mapped) {
            return mapped.withNullable(nullable);
        }
        return own;
    }

    private boolean listShapeConflict(TypeRef actual, TypeRef expected) {
        if (!(actual instanceof TypeRef.ListOf) && !(expected instanceof TypeRef.ListOf)) {
            return false;
        }
        return !sameListShape(actual, expected);
    }

    private boolean sameListShape(TypeRef actual, TypeRef expected) {
        if (actual instanceof TypeRef.ListOf actualList && expected instanceof TypeRef.ListOf expectedList) {
            return sameListShape(actualList.element(), expectedList.element());
        }
        if (actual instanceof TypeRef.ListOf || expected instanceof TypeRef.ListOf) {
            return false;
        }
        if (options.language() != Language.KOTLIN) {
            return emittedJavaClass(actual).equals(emittedJavaClass(expected));
        }
        if (actual instanceof TypeRef.Reference && expected instanceof TypeRef.Reference) {
            return emittedJavaClass(actual).equals(emittedJavaClass(expected));
        }
        if (actual instanceof TypeRef.Reference || expected instanceof TypeRef.Reference) {
            TypeRef other = actual instanceof TypeRef.Reference ? expected : actual;
            return other instanceof TypeRef.Mapped mapped && platformClass(javaPlatformType(kotlinType(mapped))) == null;
        }
        String actualType = kotlinType(actual);
        String expectedType = kotlinType(expected);
        if (actualType.equals(expectedType)) {
            return true;
        }
        return platformClass(javaPlatformType(actualType)) == null || platformClass(javaPlatformType(expectedType)) == null;
    }

    private static String leafName(TypeRef type) {
        if (type instanceof TypeRef.ListOf list) {
            return leafName(list.element());
        } else if (type instanceof TypeRef.Reference reference) {
            return reference.target().sdlName();
        } else if (type instanceof TypeRef.Mapped mapped) {
            return mapped.className();
        }
        return ((TypeRef.Builtin) type).scalar().name();
    }

    private Field field(String owner, FieldDefinition field) {
        Origin origin = SchemaLoader.origin(field);
        String identifier = checkField("field", owner, field.getName(), origin);
        String coordinate = owner + "." + field.getName();
        List<Argument> arguments = new ArrayList<>(field.getInputValueDefinitions().size());
        for (InputValueDefinition argument : field.getInputValueDefinitions()) {
            Origin argumentOrigin = SchemaLoader.origin(argument);
            String argumentIdentifier = checkMember("argument", coordinate, argument.getName(), argumentOrigin);
            arguments.add(new Argument(argument.getName(), argumentIdentifier,
                    ref(argument.getType(), null, "argument '" + coordinate + "(" + argument.getName() + ")'", argumentOrigin),
                    NodeText.value(argument.getDefaultValue()),
                    text.docs(argument, argument.getDescription(), argument.getDirectives()),
                    text.directives(argument.getDirectives()), argumentOrigin));
        }
        checkIdentifierCollisions("arguments", coordinate, arguments.stream().map(Argument::sdlName).toList(),
                arguments.stream().map(Argument::name).toList(), origin);
        return new Field(field.getName(), identifier, ref(field.getType(), coordinate, "field '" + coordinate + "'", origin), false,
                arguments, text.docs(field, field.getDescription(), field.getDirectives()), text.directives(field.getDirectives()),
                origin);
    }

    private List<ResolverContract> contracts() {
        List<ResolverContract> contracts = new ArrayList<>();
        for (Operation operation : Operation.values()) {
            MergedSchema.Root root = schema.roots.get(operation);
            MergedType type = root == null ? null : schema.types.get(root.typeName());
            if (type == null || type.kind != Kind.OBJECT) {
                continue;
            }
            List<ContractMethod> methods = new ArrayList<>();
            Origin first = null;
            for (FieldDefinition definition : type.fields) {
                Field field = field(type.name, definition);
                ContractMethod method = method(operation, type, field);
                if (options.rootContracts() == RootContracts.PER_FIELD) {
                    String simple = options.contractNameTemplate().replace("{Field}", capitalize(field.name()))
                            .replace("{Operation}", type.name);
                    contracts.add(contract(operation, null, type.name + "." + field.sdlName(), simple, List.of(method),
                            field.origin(), "the resolver contract of the field '" + method.coordinate() + "'",
                            "The option contractNameTemplate '" + options.contractNameTemplate() + "' names "));
                } else {
                    methods.add(method);
                    first = first == null ? field.origin() : first;
                }
            }
            if (options.rootContracts() == RootContracts.PER_TYPE && !methods.isEmpty()) {
                contracts.add(contract(operation, null, type.name, type.name + CONTRACT_SUFFIX, methods, first,
                        "the resolver contract of the root type '" + type.name + "'", "The root type names "));
            }
        }
        return contracts;
    }

    private List<Field> withResults(MergedType type, List<Field> fields) {
        if (options.dataFetcherResultFields().isEmpty() || options.mode() == Mode.CLIENT) {
            return fields;
        }
        List<Field> result = new ArrayList<>(fields.size());
        for (Field field : fields) {
            ResultShape shape = field.arguments().isEmpty() ? resultShape(type.name, field) : ResultShape.NONE;
            if (shape != ResultShape.NONE && declaredByInterface(type, field.sdlName())) {
                error(Diagnostic.INVALID_OPTION_VALUE, "The option dataFetcherResultFields selects '" + type.name + "." + field.sdlName()
                        + "' (" + field.origin() + "), which an interface that the type implements declares as well, so the model"
                        + " property cannot hold a DataFetcherResult. " + SUPPORTED_RESULT_TARGETS, field.origin());
                shape = ResultShape.NONE;
            }
            result.add(shape == ResultShape.NONE ? field : new Field(field.sdlName(), field.name(), field.type(), field.boxed(),
                    field.arguments(), field.docs(), field.directives(), field.origin(), shape));
        }
        return result;
    }

    private boolean declaredByInterface(MergedType type, String field) {
        for (String name : type.implemented) {
            MergedType parent = schema.types.get(name);
            if (parent != null && parent.kind == Kind.INTERFACE && names.containsKey(name)
                    && parent.fields.stream().anyMatch(it -> it.getName().equals(field))) {
                return true;
            }
        }
        return false;
    }

    private boolean selectsExistingField(String entry) {
        String coordinate = entry.endsWith("[]") ? entry.substring(0, entry.length() - 2) : entry;
        int dot = coordinate.indexOf('.');
        MergedType owner = dot < 0 ? null : schema.types.get(coordinate.substring(0, dot));
        return owner != null && owner.fields.stream().anyMatch(it -> it.getName().equals(coordinate.substring(dot + 1)));
    }

    private ContractMethod method(Operation operation, MergedType type, Field field) {
        return contractMethod(operation, type.name, field, field.arguments());
    }

    private ContractMethod contractMethod(Operation operation, String owner, Field field, List<Argument> arguments) {
        boolean subscription = operation == Operation.SUBSCRIPTION;
        ResultShape result = subscription ? ResultShape.NONE : resultShape(owner, field);
        return new ContractMethod(field.name(), new Coordinate(owner, field.sdlName()), field.type(), arguments, wrapper(subscription, owner, field), result,
                !subscription && options.optionalForNullable() && field.type().isNullable(), options.environmentParameter(), options.throwsException(), field.docs(), field.directives(), field.origin(), dataLoaders.lower(owner, field));
    }

    private Wrapper wrapper(boolean subscription, String owner, Field field) {
        if (subscription) {
            return Wrapper.generic(options.subscriptionReturnType());
        } else if (options.kotlinSuspend()) {
            return Wrapper.SUSPEND;
        }
        String returned = options.resolverReturnType();
        if (returned.equals(Options.RESOLVER_RETURN_PLAIN)) {
            return selectedAsync(owner, field) ? Wrapper.generic(COMPLETION_STAGE) : Wrapper.PLAIN;
        }
        return Wrapper.generic(returned.equals(Options.RESOLVER_RETURN_COMPLETION_STAGE) ? COMPLETION_STAGE : returned);
    }

    private boolean selectedAsync(String owner, Field field) {
        boolean found = false;
        for (int i = 0; i < options.asyncResolverFields().size(); i++) {
            String entry = options.asyncResolverFields().get(i);
            boolean matches = entry.startsWith("@")
                    ? field.directives().stream().anyMatch(it -> it.name().equals(entry.substring(1)))
                            || entry.equals("@deprecated") && field.docs().deprecation() != null
                    : entry.equals(owner) || entry.equals(owner + "." + field.sdlName());
            if (matches) {
                usedAsyncFields.add(i);
                found = true;
            }
        }
        return found;
    }

    private ResultShape resultShape(String owner, Field field) {
        ResultShape found = ResultShape.NONE;
        for (int i = 0; i < options.dataFetcherResultFields().size(); i++) {
            String entry = options.dataFetcherResultFields().get(i);
            boolean elements = entry.endsWith("[]");
            if (!(owner + "." + field.sdlName()).equals(elements ? entry.substring(0, entry.length() - 2) : entry)) {
                continue;
            }
            usedResultFields.add(i);
            if (elements && !(field.type() instanceof TypeRef.ListOf)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.INVALID_OPTION_VALUE,
                        "The option dataFetcherResultFields." + i + " is '" + entry + "', but the field '" + owner + "." + field.sdlName()
                        + "' (" + field.origin() + ") is not a list. Write '" + owner + "." + field.sdlName() + "' to wrap the value.",
                        "dataFetcherResultFields." + i, field.origin()));
            } else if (found == ResultShape.NONE || elements) {
                found = elements ? ResultShape.ELEMENTS : ResultShape.VALUE;
            }
        }
        return found;
    }

    private ResolverContract contract(Operation operation, String sourceType, String sdlName, String simple, List<ContractMethod> methods,
                                      Origin origin, String what, String source) {
        Names contractNames = new Names(sdlName, options.effectiveResolverPackage(), simple);
        String description = what + " (" + origin + ")";
        if (ROOT_TYPE_NAMES.contains(simple)) {
            error(Diagnostic.RESERVED_CONTRACT_NAME, source + description + " '" + simple + "', which is the name of a root type. Add"
                    + " text around the placeholders, for example {Field}{Operation}Resolver.", origin);
        }
        String problem = ReservedNames.typeNameProblem(options.language(), simple);
        if (problem != null) {
            error(Diagnostic.RESERVED_NAME, source + description + " '" + simple + "', which is a " + problem + ".", origin);
        }
        units.add(new Unit(contractNames.packageName(), simple, description, origin));
        return new ResolverContract(operation, contractNames, operation == null ? TYPE_RESOLVER : MARKERS.get(operation), sourceType, methods, origin);
    }

    // the fields of an object or interface type that stay record components or accessors; the others move into a type contract
    private List<Field> components(MergedType owner, List<Field> fields) {
        if (options.mode() == Mode.CLIENT) {
            return fields;
        }
        List<Field> components = new ArrayList<>(fields.size());
        List<Field> resolved = new ArrayList<>();
        Map<String, FieldDefinition> definitions = fieldDefinitions(owner);
        for (Field field : fields) {
            FieldDefinition definition = definitions.get(field.sdlName());
            boolean own = ownsResolver(owner, definition);
            boolean inherited = inheritsResolver(owner, field.sdlName());
            if (inherited) {
                continue;
            }
            if (own) {
                resolved.add(field);
            }
            if (!own || !field.arguments().isEmpty()) {
                components.add(field);
            }
        }
        if (!resolved.isEmpty()) {
            contracted.put(owner.name, resolved);
        }
        return components;
    }

    // whether an interface that the type implements, directly or not, declares the field as a resolver field of its own contract
    private boolean inheritedResolver(MergedType owner, String field) {
        for (String name : owner.implemented) {
            MergedType parent = schema.types.get(name);
            if (parent == null || parent.kind != Kind.INTERFACE) {
                continue;
            }
            for (FieldDefinition definition : parent.fields) {
                if (definition.getName().equals(field) && names.containsKey(parent.name) && resolves(parent.name, definition)) {
                    return true;
                }
            }
            if (inheritedResolver(parent, field)) {
                return true;
            }
        }
        return false;
    }

    // a field is resolved by a type contract when it has arguments (parameterizedFieldResolvers) or resolverFields selects it
    private boolean resolves(String type, FieldDefinition field) {
        boolean selected = selectedByResolverFields(type, field);
        return selected || options.parameterizedFieldResolvers() && !field.getInputValueDefinitions().isEmpty();
    }

    private boolean selectedByResolverFields(String type, FieldDefinition field) {
        boolean found = false;
        for (int i = 0; i < options.resolverFields().size(); i++) {
            String entry = options.resolverFields().get(i);
            boolean matches = entry.startsWith("@")
                    ? field.getDirectives().stream().anyMatch(it -> it.getName().equals(entry.substring(1)))
                    : entry.equals(type) || entry.equals(type + "." + field.getName());
            if (matches) {
                usedResolverFields.add(i);
                found = true;
            }
        }
        return found;
    }

    private List<ResolverContract> typeContracts() {
        List<ResolverContract> result = new ArrayList<>();
        for (MergedType type : schema.types.values()) {
            List<Field> fields = contracted.get(type.name);
            if (fields == null) {
                continue;
            }
            Names source = names.get(type.name);
            String sourceClass = source.packageName() + "." + source.simpleName();
            List<ContractMethod> methods = new ArrayList<>(fields.size());
            for (Field field : fields) {
                methods.add(typeMethod(type, field));
            }
            String kind = type.kind == Kind.INTERFACE ? "interface type" : "object type";
            if (options.typeContracts() == TypeContracts.PER_TYPE) {
                result.add(contract(null, sourceClass, type.name, typeContractName(type.name, null), methods, fields.get(0).origin(),
                        "the resolver contract of the " + kind + " '" + type.name + "'", "The " + kind + " names "));
            } else {
                for (ContractMethod method : methods) {
                    result.add(contract(null, sourceClass, type.name + "." + method.coordinate().fieldName(),
                            typeContractName(type.name, method.name()), List.of(method), method.origin(),
                            "the resolver contract of the field '" + method.coordinate() + "'", "The field names "));
                }
            }
        }
        return result;
    }

    private String typeContractName(String type, String field) {
        String template = options.typeContractNameTemplate();
        if (template.isEmpty()) {
            return field == null ? type + TYPE_CONTRACT_SUFFIX : type + capitalize(field) + TYPE_CONTRACT_SUFFIX;
        }
        return template.replace("{Type}", type).replace("{Field}", field == null ? "" : capitalize(field));
    }

    // an argument with a default value may be left out, so its parameter is nullable
    private ContractMethod typeMethod(MergedType type, Field field) {
        List<Argument> arguments = new ArrayList<>(field.arguments().size());
        for (Argument argument : field.arguments()) {
            arguments.add(argument.defaultValue() == null ? argument : new Argument(argument.sdlName(), argument.name(),
                    nullable(argument.type()), argument.defaultValue(), argument.docs(), argument.directives(), argument.origin()));
        }
        return contractMethod(null, type.name, field, arguments);
    }

    private static TypeRef nullable(TypeRef type) {
        if (type instanceof TypeRef.Builtin builtin) {
            return new TypeRef.Builtin(builtin.scalar(), true);
        } else if (type instanceof TypeRef.Mapped mapped) {
            return mapped.withNullable(true);
        } else if (type instanceof TypeRef.Reference reference) {
            return new TypeRef.Reference(reference.target(), true);
        }
        return new TypeRef.ListOf(((TypeRef.ListOf) type).element(), true);
    }

    private static String capitalize(String name) {
        int first = name.codePointAt(0);
        return new StringBuilder().appendCodePoint(Character.toUpperCase(first)).append(name, Character.charCount(first), name.length())
                .toString();
    }

    private void register(MergedType type, String kindName) {
        Names generated = names.get(type.name);
        String problem = ReservedNames.typeNameProblem(options.language(), generated.simpleName());
        if (problem != null) {
            error(Diagnostic.RESERVED_NAME, "The " + kindName + " '" + type.name + "' (" + type.origin + ") cannot be generated as the class "
                    + generated.simpleName() + ": it is a " + problem + ". Rename it in the schema or set typeNamePrefix or typeNameSuffix.",
                    type.origin);
        }
        units.add(new Unit(generated.packageName(), generated.simpleName(), "the " + kindName + " '" + type.name + "' (" + type.origin + ")", type.origin));
    }

    private List<NameClass> nameClasses() {
        List<NameClass> classes = new ArrayList<>();
        if (options.nameConstants() == NameConstants.NONE) {
            return classes;
        }
        String namesPackage = options.effectiveNamesPackage();
        units.add(new Unit(namesPackage, TYPE_NAMES_CLASS, "the class of the type name constants", null));
        List<Pending> shared = new ArrayList<>();
        for (MergedType type : schema.types.values()) {
            if (options.nameConstants() != NameConstants.TYPES && !isRoot(type) && !names.containsKey(type.name)) {
                continue;
            }
            boolean fielded = type.kind == Kind.OBJECT || type.kind == Kind.INTERFACE || type.kind == Kind.INPUT;
            String typeDescription = "the type '" + type.name + "' (" + type.origin + ")";
            if (fielded && options.nameConstants() == NameConstants.FIELDS) {
                Names generated = names.get(type.name);
                String simple = (generated == null ? type.name : generated.simpleName()) + NAMES_SUFFIX;
                units.add(new Unit(namesPackage, simple, "the class of the name constants of " + typeDescription, type.origin));
                List<Pending> constants = new ArrayList<>();
                constants.add(new Pending(new NameConstant(TYPE_CONSTANT, type.name, type.origin), typeDescription));
                if (type.kind == Kind.INPUT) {
                    for (InputValueDefinition field : type.inputFields) {
                        constants.add(fieldConstant(type, field.getName(), SchemaLoader.origin(field)));
                    }
                } else {
                    for (FieldDefinition field : type.fields) {
                        constants.add(fieldConstant(type, field.getName(), SchemaLoader.origin(field)));
                    }
                }
                addClass(classes, namesPackage, simple, constants);
            } else {
                shared.add(new Pending(new NameConstant(constantName(type.name), type.name, type.origin), typeDescription));
            }
        }
        if (!shared.isEmpty()) {
            addClass(classes, namesPackage, TYPE_NAMES_CLASS, shared);
        }
        return classes;
    }

    private static Pending fieldConstant(MergedType owner, String field, Origin origin) {
        String constant = constantName(field);
        if (constant.equals(TYPE_CONSTANT)) {
            constant += FIELD_SUFFIX;
        }
        return new Pending(new NameConstant(constant, field, origin),
                "the field '" + owner.name + "." + field + "' (" + origin + ")");
    }

    private void addClass(List<NameClass> classes, String packageName, String simpleName, List<Pending> pending) {
        Map<String, Pending> seen = new HashMap<>();
        List<NameConstant> constants = new ArrayList<>(pending.size());
        for (Pending item : pending) {
            Pending first = seen.putIfAbsent(item.constant().name(), item);
            if (first != null) {
                error(Diagnostic.NAME_COLLISION, "Two schema elements generate the constant " + item.constant().name() + " in the class "
                        + packageName + "." + simpleName + ": " + first.description() + " and " + item.description() + ". Rename one of"
                        + " them in the schema.", item.constant().origin());
            }
            constants.add(item.constant());
        }
        classes.add(new NameClass(packageName, simpleName, constants));
    }

    /**
     * The identifier of the constant of a schema name: the name in upper case, with an underscore before each word, so that
     * {@code fooBar} gives {@code FOO_BAR} and {@code HTTPStatus} gives {@code HTTP_STATUS}. GraphQL names are ASCII, so the
     * case conversion does not depend on the locale. The name {@code _} gives {@code UNDERSCORE}, since {@code _} alone is not a
     * portable source identifier.
     *
     * @param name the schema name
     * @return the identifier
     */
    static String constantName(String name) {
        if (name.equals("_")) {
            return "UNDERSCORE";
        }
        StringBuilder out = new StringBuilder(name.length() + 4);
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (i > 0 && Character.isUpperCase(c)) {
                char previous = name.charAt(i - 1);
                boolean startsWord = i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1));
                if (Character.isLowerCase(previous) || Character.isDigit(previous) || Character.isUpperCase(previous) && startsWord) {
                    out.append('_');
                }
            }
            out.append(Character.toUpperCase(c));
        }
        return out.toString();
    }

    private void collisions() {
        Map<String, Unit> seen = new HashMap<>();
        for (Unit unit : units) {
            Unit first = seen.putIfAbsent(unit.folded(), unit);
            if (first == null) {
                continue;
            }
            String message = first.qualified().equals(unit.qualified())
                    ? "Two schema elements generate the class " + unit.qualified() + ": " + first.description() + " and "
                    + unit.description() + ". Rename one of them in the schema, or set typeNamePrefix, typeNameSuffix or a package option."
                    : "Two schema elements generate classes whose names differ only in case, so they overwrite each other on a"
                    + " case-insensitive file system: " + first.description() + " generates " + first.qualified() + " and "
                    + unit.description() + " generates " + unit.qualified()
                    + ". Rename one of them in the schema, or set typeNamePrefix, typeNameSuffix or a package option.";
            error(Diagnostic.NAME_COLLISION, message, unit.origin() != null ? unit.origin() : first.origin());
        }
    }

    String checkField(String what, String owner, String name, Origin origin) {
        boolean client = options.mode() == Mode.CLIENT;
        String identifier = client ? name : checkMember(what, owner, name, origin);
        String component = client ? ClientIdentifiers.of(name) : identifier;
        if (OBJECT_METHODS.contains(component)) {
            error(Diagnostic.OBJECT_METHOD_NAME, "The " + what + " '" + owner + "." + name + "' (" + origin + ") clashes with a method of"
                    + " java.lang.Object: a record component cannot be named " + component + ". "
                    + (client ? "Rename it in the schema." : RENAME_ADVICE + owner + "." + name + "."), origin);
        }
        return identifier;
    }

    // the identifier of a field or an enum value of the server models: the entry of identifierMappings, else the SDL name
    String checkMember(String what, String owner, String name, Origin origin) {
        String key = owner + "." + name;
        String mapped = options.identifierMappings().get(key);
        if (mapped == null) {
            checkReserved(what, key, name, origin, RENAME_ADVICE + key + ".");
            checkGroovyProperty(what, key, name, origin);
            return name;
        }
        String language = ReservedNames.languageOf(options.language(), mapped);
        if (language != null) {
            error(Diagnostic.RESERVED_NAME, "The option identifierMappings." + key + " maps the " + what + " '" + key + "' (" + origin
                    + ") to " + mapped + ", which is a " + language + " keyword. Choose another identifier.", origin);
        }
        checkGroovyProperty(what, key, mapped, origin);
        return mapped;
    }

    // a guarded Groovy field is bound by the property of its getter, whose name has the first letter lower-cased; an argument is a parameter
    private void checkGroovyProperty(String what, String key, String identifier, Origin origin) {
        if (options.language() != Language.GROOVY || what.startsWith("enum") || what.equals("argument") || identifier.isEmpty()
                || !Character.isUpperCase(identifier.charAt(0))) {
            return;
        }
        String property = Character.toLowerCase(identifier.charAt(0)) + identifier.substring(1);
        if (!property.equals("threadsafe") && ReservedNames.languageOf(Language.GROOVY, property) != null) {
            error(Diagnostic.RESERVED_NAME, "The " + what + " '" + key + "' (" + origin + ") is generated as " + identifier
                    + ", whose Groovy property name " + property + " is a keyword. Choose another identifier with the option identifierMappings."
                    + key + ".", origin);
        }
    }

    void checkIdentifierCollisions(String what, String owner, List<String> sdlNames, List<String> identifiers, Origin origin) {
        if (options.identifierMappings().isEmpty()) {
            return;
        }
        Map<String, String> seen = new HashMap<>();
        for (int i = 0; i < identifiers.size(); i++) {
            String first = seen.putIfAbsent(identifiers.get(i), sdlNames.get(i));
            if (first != null) {
                error(Diagnostic.NAME_COLLISION, "The " + what + " names '" + first + "' and '" + sdlNames.get(i) + "' of '" + owner + "' ("
                        + origin + ") both generate the name " + identifiers.get(i) + ". Change the entries of the option identifierMappings.",
                        origin);
            }
        }
    }

    void checkLegacySetters(String what, String owner, Map<String, Presence> positions, Origin origin) {
        if (options.clientStyle() != ClientStyle.APOLLO_LEGACY) {
            return;
        }
        positions.forEach((name, presence) -> LEGACY_SETTER_SUFFIXES.stream()
                .filter(suffix -> presence != Presence.REQUIRED && positions.containsKey(name + suffix))
                .forEach(suffix -> error(Diagnostic.CLIENT_NAME_COLLISION, "The " + what + " '" + name + "' and '" + name + suffix + "' of '" + owner
                        + "' (" + origin + ") both generate a builder setter named " + name + suffix + " in the legacy client style: a position that may be"
                        + " left out also gets the setters " + name + "Input and " + name + "IfNotNull, and one clashes with the setter of '" + name + suffix
                        + "'. Rename one of them in the schema or the document.", origin)));
    }

    void checkClientNames(String what, String owner, List<String> names, Origin origin) {
        Map<String, String> seen = new HashMap<>();
        for (String name : names) {
            String identifier = ClientIdentifiers.of(name);
            String first = seen.putIfAbsent(identifier, name);
            if (first != null) {
                error(Diagnostic.CLIENT_NAME_COLLISION, "The " + what + " names '" + first + "' and '" + name + "' of '" + owner + "' ("
                        + origin + ") both generate the name " + identifier + ". Rename one of them in the schema or the document.", origin);
            }
        }
    }

    private void checkReserved(String what, String element, String name, Origin origin, String advice) {
        String language = ReservedNames.languageOf(options.language(), name);
        if (language != null) {
            error(Diagnostic.RESERVED_NAME, "The " + what + " '" + element + "' (" + origin + ") cannot be generated: " + name + " is a "
                    + language + " keyword. " + advice, origin);
        }
    }

    private TypeRef ref(Type<?> type, String mappingKey, String where, Origin origin) {
        return ref(type, true, mappingKey, where, origin);
    }

    TypeRef ref(Type<?> type, boolean nullable, String mappingKey, String where, Origin origin) {
        if (type instanceof NonNullType nonNull) {
            return ref(nonNull.getType(), false, mappingKey, where, origin);
        } else if (type instanceof ListType list) {
            return new TypeRef.ListOf(ref(list.getType(), true, mappingKey, where, origin), nullable);
        }
        String name = ((TypeName) type).getName();
        String mapped = mappingKey != null ? options.typeMappings().get(mappingKey) : null;
        boolean byName = false;
        if (mapped != null) {
            usedMappings.add(mappingKey);
        } else {
            mapped = mapping(name);
            if (mapped != null) {
                usedMappings.add(name);
                byName = true;
            }
        }
        if (mapped != null) {
            ScalarWireForm wire = byName ? wireForm(name, mapped) : null;
            if (wire != null) {
                return new TypeRef.Mapped(mapped, nullable, name, wire);
            }
            return byName && customScalar(name) && options.scalarCodecs().containsKey(name) ? new TypeRef.Mapped(mapped, nullable, name, null)
                    : new TypeRef.Mapped(mapped, nullable);
        }
        BuiltinScalar builtin = BUILTIN.get(name);
        if (builtin != null) {
            return new TypeRef.Builtin(builtin, nullable);
        }
        MergedType target = schema.types.get(name);
        if (target == null) {
            error(Diagnostic.UNKNOWN_TYPE, "The type '" + name + "' of the " + where + " (" + origin + ") is not defined in the schema files and"
                    + " has no entry in the option typeMappings.", origin);
            return new TypeRef.Reference(new Names(name, options.effectiveModelPackage(), name), nullable);
        }
        if (isRoot(target)) {
            error(Diagnostic.ROOT_TYPE_REFERENCE, "The " + where + " (" + origin + ") has the root type '" + name + "' as its type, and"
                    + " the generator makes no model of a root type. Map it with the option typeMappings." + name + ".", origin);
        }
        Names names = this.names.get(name);
        return new TypeRef.Reference(names != null ? names : new Names(name, options.effectiveModelPackage(), name), nullable);
    }

    private record Declared(String owner, Field field) {
    }

    private record Pending(NameConstant constant, String description) {
    }

    private record Unit(String packageName, String simpleName, String description, Origin origin) {
        String qualified() {
            return packageName.isEmpty() ? simpleName : packageName + "." + simpleName;
        }

        String folded() {
            return qualified().toLowerCase(Locale.ROOT);
        }
    }
}

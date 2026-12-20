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

import graphql.language.Argument;
import graphql.language.Directive;
import graphql.language.Field;
import graphql.language.FieldDefinition;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.ListType;
import graphql.language.Node;
import graphql.language.NonNullType;
import graphql.language.OperationDefinition;
import graphql.language.Selection;
import graphql.language.SelectionSet;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.language.VariableDefinition;
import io.micronaut.graphql.tools.codegen.ClientStyle;
import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.Language;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.OperationPackages;
import io.micronaut.graphql.tools.codegen.Origin;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.client.OperationDocument;
import io.micronaut.graphql.tools.codegen.ir.client.Payload;
import io.micronaut.graphql.tools.codegen.ir.client.SelectedArgument;
import io.micronaut.graphql.tools.codegen.ir.client.SelectedField;
import io.micronaut.graphql.tools.codegen.ir.client.Variable;
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.BuiltinScalar;
import io.micronaut.graphql.tools.codegen.ir.shared.Docs;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.Operation;
import io.micronaut.graphql.tools.codegen.ir.shared.Presence;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.schema.MergedSchema.MergedType;
import io.micronaut.graphql.tools.codegen.schema.MergedSchema.MergedType.Kind;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The rules of client mode: they assemble the operation documents, validate them against the schema and lower them into the
 * operations, the fragments and the result models of the IR.
 *
 * <p>The result models follow the selection sets. A selection set on an object type is one record, named by the path from the
 * operation: {@code <Operation>Data} for the {@code data} object, and the path of the parent followed by the response key for a
 * field below it. A selection set on an interface or union is a sealed interface with one record for each object type that a type
 * condition of the selection singles out, and an {@code Other} record for every other object type. A named fragment is an interface
 * that the records which spread it implement. A field that a {@code @skip} or {@code @include} can remove from the response has a
 * nullable type, even when its schema type is non-null.</p>
 *
 * <p>A record implements an interface only when it can: every field of the interface has the same type in the record, and a field
 * with a selection set selects exactly what the interface selects there. Java generics are invariant, so a list of the records
 * of one selection is not a list of the interface of another. When a record cannot implement the interface of a fragment it spreads,
 * it keeps the fields and a warning says so.</p>
 */
final class ClientLowering {

    private static final Set<String> OBJECT_METHOD_SIGNATURES = Set.of("equals(java.lang.Object)", "hashCode()", "toString()",
            "getClass()", "notify()", "notifyAll()", "wait()", "wait(long)", "wait(long,int)");

    private static final String SKIP = "skip";
    private static final String INCLUDE = "include";
    private static final String SCHEMA_FIELD = "__schema";
    private static final String TYPE_FIELD = "__type";
    private static final String OTHER = "Other";
    private static final String AS = "As";
    private static final String DATA = "Data";
    private static final String VARIABLES = "Variables";
    private static final String BUILDER = "Builder";
    private static final String FRAGMENTS = "Fragments";
    private static final String FRAGMENTS_COMPONENT = "fragments";
    private static final String HOLDER_FIELD_DOCS = "The fragments that the selection spreads, each read from the same object as the selection.";
    private static final String HOLDER_DOCS = "The fragments that a selection spreads, each a record that is read from the same object as the selection.";
    private static final String FRAGMENT_CLASS_DOCS = "A fragment, shared by every operation that spreads it: it is read from the object of the selection that spreads it.";
    private static final String READER = "Reader";
    private static final Set<String> READER_TYPES = Set.of("Wire", "Reader", FRAGMENTS);
    private static final Comparator<FragmentModel> FRAGMENT_MODEL_ORDER =
            Comparator.comparing(FragmentModel::fragment).thenComparing(FragmentModel::path);

    private final Lowering lowering;
    // the path of each operation document relative to its own directory, by its origin: the directory is the package of a request class
    private Map<String, String> relativePaths = Map.of();
    private final MergedSchema schema;
    private final List<Diagnostic> diagnostics;
    private final Options options;
    private final String modelPackage;
    private final String fragmentPackage;
    // the package of the types that named() makes: the model package, and the fragment package while a fragment is lowered
    private String home;
    private final Map<String, Set<String>> supertypes = new HashMap<>();
    // the fragments with __typename injected, one instance for each name, so that the selections of two operations that spread a
    // fragment are the same nodes
    private final Map<String, FragmentDefinition> canonical = new TreeMap<>();
    private final Set<String> fragmentPaths = new HashSet<>();
    private final Map<String, List<FragmentModel>> fragmentModels = new HashMap<>();
    private final Map<FragmentModel, String> renamedFragmentModels;
    private String fragmentOwner;
    private final Map<String, Interface> fragmentInterfaces = new HashMap<>();
    private final Map<String, io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition> fragmentNodes = new TreeMap<>();
    private final List<OperationDocument> operations = new ArrayList<>();
    private final List<ModelType> models = new ArrayList<>();
    private final List<AbstractType> abstractTypes = new ArrayList<>();
    private final Set<String> reached = new HashSet<>();
    // the records of the operation that is lowered that spread fragments: each has a holder, and the holders and the fragment records are
    // made when the types of the selections have their names
    private final List<Holder> holders = new ArrayList<>();
    private final boolean nesting;
    // the styles in which every result record has the field __typename, which the document always selects
    private final boolean typenames;
    // the request classes of the nested styles, by qualified name: the types of an operation are nested in its request class
    private final Map<String, String> requestClasses = new HashMap<>();
    // the nested types of the operation that is lowered: its request class and the names that it holds; null outside such an operation
    private Scope scope;
    // the abstract type of the fragment whose members are made; the fields of that type are known to its members as well
    private String ambient;
    // the abstract type of the fragment whose member is walked, for the conditions that apply to every member of it
    private String rootScope;

    ClientLowering(Lowering lowering, MergedSchema schema, List<Diagnostic> diagnostics, Map<FragmentModel, String> renamedFragmentModels) {
        this.lowering = lowering;
        this.schema = schema;
        this.diagnostics = diagnostics;
        this.options = lowering.options();
        this.modelPackage = options.effectiveModelPackage();
        this.fragmentPackage = options.effectiveFragmentPackage();
        this.renamedFragmentModels = renamedFragmentModels;
        this.home = modelPackage;
        // the styles that nest the types of an operation in its request class and read the whole data object
        this.nesting = options.clientStyle() == ClientStyle.APOLLO_LEGACY;
        this.typenames = options.clientStyle() != ClientStyle.DEFAULT;
    }

    Result lower(OperationDocuments.Parsed parsed) {
        relativePaths = parsed.relative();
        ClientSchema.Built built = ClientSchema.build(schema, options.deprecatedRequiredInputs(), diagnostics);
        if (built.schema() == null) {
            diagnostics.add(built.diagnostic());
            return result();
        }
        OperationAssembler assembler = new OperationAssembler(built.schema(), typenames);
        Map<OperationDefinition, OperationAssembler.Assembled> assembled = new LinkedHashMap<>();
        for (OperationDefinition operation : parsed.operations()) {
            OperationAssembler.Assembled one = assembler.assemble(operation, parsed.fragments(), diagnostics);
            if (one != null) {
                assembled.put(operation, one);
            }
        }
        // an operation that failed does not stop the checks of the others: the IR is dropped when a diagnostic is an error
        assembled.forEach((operation, one) -> one.fragments().forEach(canonical::putIfAbsent));
        if (!nesting && renamedFragmentModels.isEmpty()) {
            canonical.keySet().forEach(name -> fragmentPaths.add(name.toLowerCase(Locale.ROOT)));
        }
        assembled.forEach(this::operation);
        checkClientMethods();
        closeInputs();
        return result();
    }

    private Result result() {
        return new Result(operations, new ArrayList<>(fragmentNodes.values()), models, abstractTypes, reached);
    }

    // the methods of the generated interface and of the generated class: the interface has a method for each query and mutation, and the class
    // has the same method and a future method, which adds Options.CLIENT_CLASS_ASYNC_SUFFIX to the name
    private void checkClientMethods() {
        boolean declarative = options.generateInterface();
        boolean plain = options.generateClientClass();
        if (!declarative && !plain) {
            return;
        }
        String target = declarative ? plain ? "client interface and client class" : "client interface" : "client class";
        String reason = declarative ? "the declarative client cannot run a subscription" : "an HTTP call of the generated client cannot run a subscription";
        Map<String, OperationDocument> methods = new HashMap<>();
        for (OperationDocument operation : operations) {
            String operationName = operation.names().sdlName();
            if (operation.kind() == Operation.SUBSCRIPTION) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.SUBSCRIPTION_NOT_IN_INTERFACE,
                        "The subscription '" + operationName + "' has no method in the generated " + target + ": " + reason
                                + ". Its request class and result types are still generated.", null, operation.origin()));
                continue;
            }
            String methodName = ClientIdentifiers.operationMethodName(operationName);
            String keyword = ReservedNames.languageOf(Language.JAVA, methodName);
            if (keyword != null) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.RESERVED_NAME,
                        "The operation '" + operationName + "' cannot generate the client method '" + methodName + "': it is a "
                                + keyword + " keyword.", null, operation.origin()));
            }
            String signature = methodName + "(" + String.join(",", operation.variables().stream()
                    .map(this::interfaceParameterType).toList()) + ")";
            if (OBJECT_METHOD_SIGNATURES.contains(signature)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.OBJECT_METHOD_NAME,
                        "The operation '" + operationName + "' generates the client method '" + signature
                                + "', which conflicts with a method of java.lang.Object.", null, operation.origin()));
            }
            claim(methods, methodName, operation);
            if (plain) {
                claim(methods, methodName + Options.CLIENT_CLASS_ASYNC_SUFFIX, operation);
            }
        }
    }

    private void claim(Map<String, OperationDocument> methods, String methodName, OperationDocument operation) {
        OperationDocument first = methods.putIfAbsent(methodName, operation);
        if (first != null) {
            diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.CLIENT_NAME_COLLISION,
                    "The operations '" + first.names().sdlName() + "' and '" + operation.names().sdlName()
                            + "' both generate the client method '" + methodName + "'. Rename one of the operations.", null,
                    operation.origin()));
        }
    }

    private String interfaceParameterType(Variable variable) {
        if (variable.presence() != Presence.REQUIRED) {
            return "io.micronaut.graphql.tools.client.InputValue";
        }
        TypeRef type = variable.type();
        if (type instanceof TypeRef.ListOf) {
            return "java.util.List";
        }
        if (type instanceof TypeRef.Builtin builtin) {
            return switch (builtin.scalar()) {
                case ID, STRING -> "java.lang.String";
                case INT -> "int";
                case FLOAT -> "double";
                case BOOLEAN -> "boolean";
            };
        }
        if (type instanceof TypeRef.Mapped mapped) {
            return javaTypeName(mapped.className());
        }
        return ((TypeRef.Reference) type).target().qualifiedName();
    }

    private static String javaTypeName(String name) {
        return switch (name) {
            case "Object" -> "java.lang.Object";
            case "String" -> "java.lang.String";
            case "Integer" -> "java.lang.Integer";
            case "Long" -> "java.lang.Long";
            case "Double" -> "java.lang.Double";
            case "Boolean" -> "java.lang.Boolean";
            default -> name;
        };
    }

    // ----- operations

    private void operation(OperationDefinition operation, OperationAssembler.Assembled assembled) {
        String name = operation.getName();
        String base = capitalize(name);
        Origin origin = SchemaLoader.origin(operation);
        Operation kind = Operation.valueOf(operation.getOperation().name());
        Names request = nesting ? requestClass(name, base, kind, origin) : named(name, base);
        register(request, "request class of the operation '" + name + "'", origin);
        scope = nesting ? new Scope(request, new HashSet<>(List.of(BUILDER, VARIABLES))) : null;
        if (scope != null) {
            scope.taken().add(request.simpleName());
        }
        try {
            operation(operation, assembled, name, base, origin, kind, request);
        } finally {
            scope = null;
        }
    }

    private void operation(OperationDefinition operation, OperationAssembler.Assembled assembled, String name, String base, Origin origin,
                           Operation kind, Names request) {
        Names variablesType = nesting ? nestedName(name, VARIABLES) : named(name, base + VARIABLES);
        register(variablesType, "variables type of the operation '" + name + "'", origin);
        List<Variable> variables = new ArrayList<>();
        lowering.checkClientNames("variables", name, operation.getVariableDefinitions().stream().map(VariableDefinition::getName).toList(), origin);
        for (VariableDefinition variable : operation.getVariableDefinitions()) {
            Origin at = SchemaLoader.origin(variable);
            lowering.checkField("variable", name, variable.getName(), at);
            String where = "variable $" + variable.getName() + " of the operation '" + name + "' (" + at + ")";
            TypeRef type = shape(variable.getType(), true, (typeName, nullable) -> {
                reach(typeName);
                return lowering.ref(TypeName.newTypeName(typeName).build(), nullable, null, where, at);
            });
            String defaultValue = NodeText.value(variable.getDefaultValue());
            variables.add(new Variable(variable.getName(), type, defaultValue, Presence.of(type, defaultValue != null), at));
        }
        lowering.checkLegacySetters("variables", name, variables.stream().collect(Collectors.toMap(
                v -> ClientIdentifiers.of(v.name()), Variable::presence, (a, b) -> a, TreeMap::new)), origin);
        String root = rootType(kind);
        io.micronaut.graphql.tools.codegen.ir.client.SelectionSet selection = selection(assembled.operation().getSelectionSet(), root, origin);
        Flat flat = flatten(List.of(new Sub(assembled.operation().getSelectionSet(), false)), root);
        if (typenames && kind == Operation.SUBSCRIPTION) {
            subscriptionTypename(flat);
        }
        for (Group group : flat.groups.values()) {
            if (group.fieldName.equals(SCHEMA_FIELD) || group.fieldName.equals(TYPE_FIELD)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.OPERATION_INVALID, "The operation '" + name
                        + "' selects the introspection field " + group.fieldName + " at " + originOf(group.nodes.get(0), origin)
                        + ", and the generator makes no result model of an introspection query. Send it with the low-level client.",
                        null, origin));
                return;
            }
        }
        TypeRef result;
        Payload payload = nesting ? Payload.DATA : assembled.payload();
        if (payload == Payload.DATA) {
            Names data = nesting ? nestedType(root, DATA) : named(root, base + DATA);
            record(base + DATA, base, root, flat, data, null, null, false, origin);
            result = new TypeRef.Reference(data, false);
        } else {
            result = rootField(base, root, flat.groups.values().iterator().next(), origin);
        }
        for (String fragment : assembled.fragments().keySet()) {
            fragmentInterface(fragment);
        }
        fragmentRecords();
        operations.add(new OperationDocument(request, kind, variables, variablesType, payload, result, selection,
                assembled.text(), assembled.hash(), new ArrayList<>(assembled.fragments().keySet()), origin));
    }

    // the root of a subscription cannot select __typename, so its data record has the component and the reply leaves it null
    private static void subscriptionTypename(Flat flat) {
        Map<String, Group> groups = new LinkedHashMap<>();
        Group typename = new Group(OperationAssembler.TYPENAME, OperationAssembler.TYPENAME);
        typename.nodes.add(Field.newField(OperationAssembler.TYPENAME).build());
        typename.removable.add(true);
        groups.put(typename.key, typename);
        groups.putAll(flat.groups);
        flat.groups.clear();
        flat.groups.putAll(groups);
    }

    // the request class of a nested style: the operation name with the suffix of its kind unless it already ends with it
    private Names requestClass(String name, String base, Operation kind, Origin origin) {
        String suffix = kind.name().charAt(0) + kind.name().substring(1).toLowerCase(java.util.Locale.ROOT);
        Names request = named(name, base.endsWith(suffix) ? base : base + suffix, operationPackage(name, origin));
        String clash = requestClasses.putIfAbsent(request.qualifiedName(), name);
        if (clash != null) {
            collision("The operations '" + clash + "' and '" + name + "' both generate the request class " + request.qualifiedName()
                    + ". Rename one of them.", origin);
        }
        for (String type : schema.types.keySet()) {
            Names generated = lowering.namesOf(type);
            boolean samePackage = generated == null || generated.packageName().equals(request.packageName());
            if (type.equals(request.simpleName()) && samePackage || generated != null && generated.qualifiedName().equals(request.qualifiedName())) {
                collision("The request class " + request.qualifiedName() + " of the operation '" + name + "' has the name of the schema type '"
                        + type + "'. Rename the operation or the type, or set typeNamePrefix or typeNameSuffix.", origin);
            }
        }
        return request;
    }

    // the package of a request class: the model package, and with the operation packages of the source the dotted directory of its document
    private String operationPackage(String name, Origin origin) {
        if (options.operationPackages() != OperationPackages.SOURCE) {
            return modelPackage;
        }
        String relative = relativePaths.getOrDefault(origin.path(), origin.path());
        int slash = relative.lastIndexOf('/');
        if (slash <= 0) {
            return modelPackage;
        }
        StringBuilder packageName = new StringBuilder(modelPackage);
        for (String segment : relative.substring(0, slash).split("/")) {
            if (!isPackageSegment(segment)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.INVALID_OPERATION_PACKAGE, "The document "
                        + origin.path() + " of the operation '" + name + "' is in a directory with the segment '" + segment
                        + "', which is not a Java package name, and operationPackages SOURCE makes the package of the request class from it."
                        + " Rename the directory, or use operationPackages MODEL.", null, origin));
                return modelPackage;
            }
            packageName.append('.').append(segment);
        }
        return packageName.toString();
    }

    private static boolean isPackageSegment(String segment) {
        return !segment.isEmpty() && Character.isJavaIdentifierStart(segment.codePointAt(0))
                && segment.codePoints().allMatch(Character::isJavaIdentifierPart) && ReservedNames.languageOf(Language.JAVA, segment) == null;
    }

    private void collision(String message, Origin origin) {
        diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.CLIENT_NAME_COLLISION, message, null, origin));
    }

    // an operation that selects one root field returns that field's value
    private TypeRef rootField(String base, String root, Group group, Origin origin) {
        FieldDefinition definition = definition(root, group.fieldName);
        if (definition == null) {
            // __typename: the name of the root type
            return fieldType(root, group, null, null);
        }
        boolean composite = composite(definition.getType());
        Names child = composite ? named(baseName(definition.getType()), base + capitalize(group.key)) : null;
        TypeRef type = fieldType(root, group, definition, child);
        if (composite) {
            derive(new Pending(child, base + capitalize(group.key), baseName(definition.getType()), selections(group), origin));
        }
        return type;
    }

    private String rootType(Operation kind) {
        MergedSchema.Root root = schema.roots.get(kind);
        return root == null ? kind.name().charAt(0) + kind.name().substring(1).toLowerCase(java.util.Locale.ROOT) : root.typeName();
    }

    // ----- the selection IR

    private io.micronaut.graphql.tools.codegen.ir.client.SelectionSet selection(SelectionSet set, String parentType, Origin fallback) {
        List<SelectedField> fields = new ArrayList<>();
        List<io.micronaut.graphql.tools.codegen.ir.client.InlineFragment> inline = new ArrayList<>();
        List<io.micronaut.graphql.tools.codegen.ir.client.FragmentSpread> spreads = new ArrayList<>();
        for (Selection<?> selection : set.getSelections()) {
            Origin origin = originOf(selection, fallback);
            if (selection instanceof Field field) {
                fields.add(selectedField(field, parentType, origin));
            } else if (selection instanceof InlineFragment fragment) {
                String condition = fragment.getTypeCondition() == null ? null : fragment.getTypeCondition().getName();
                inline.add(new io.micronaut.graphql.tools.codegen.ir.client.InlineFragment(condition,
                        selection(fragment.getSelectionSet(), condition == null ? parentType : condition, origin),
                        lowering.text().directives(fragment.getDirectives()), origin));
            } else if (selection instanceof FragmentSpread spread) {
                spreads.add(new io.micronaut.graphql.tools.codegen.ir.client.FragmentSpread(spread.getName(),
                        lowering.text().directives(spread.getDirectives()), origin));
            }
        }
        return new io.micronaut.graphql.tools.codegen.ir.client.SelectionSet(fields, inline, spreads);
    }

    private SelectedField selectedField(Field field, String parentType, Origin origin) {
        List<SelectedArgument> arguments = new ArrayList<>();
        for (Argument argument : field.getArguments()) {
            arguments.add(new SelectedArgument(argument.getName(), NodeText.value(argument.getValue())));
        }
        FieldDefinition definition = definition(parentType, field.getName());
        TypeRef type;
        io.micronaut.graphql.tools.codegen.ir.client.SelectionSet sub = null;
        if (definition == null) {
            type = new TypeRef.Builtin(BuiltinScalar.STRING, false);
        } else {
            String where = "field '" + parentType + "." + field.getName() + "' selected at " + origin;
            type = shape(definition.getType(), true, (typeName, nullable) -> isComposite(typeName)
                    ? new TypeRef.Reference(new Names(typeName, "", typeName), nullable)
                    : leaf(typeName, nullable, parentType + "." + field.getName(), where, origin));
            if (field.getSelectionSet() != null) {
                sub = selection(field.getSelectionSet(), baseName(definition.getType()), origin);
            }
        }
        return new SelectedField(field.getAlias(), field.getName(), arguments, type, sub, lowering.text().directives(field.getDirectives()),
                origin);
    }

    private io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition fragmentNode(String name) {
        FragmentDefinition fragment = canonical.get(name);
        Origin origin = SchemaLoader.origin(fragment);
        String condition = fragment.getTypeCondition().getName();
        return new io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition(named(name, nesting ? capitalize(name) : name), condition,
                selection(fragment.getSelectionSet(), condition, origin), origin);
    }

    // ----- result models

    // a record for a selection that is on an object type, or for one object type of an abstract selection
    private ModelType record(String path, String childPrefix, String scopeType, Flat flat, Names names, Interface sealed, Names sealedNames,
                        boolean union, Origin origin) {
        register(names, scope != null && names.equals(scope.request()) ? "fragment '" + path + "'" : "result model '" + path + "'", origin);
        // a nested style names a type before the types below it and numbers them in document order, so the types below are made at once
        // and this model keeps its place before them
        int slot = -1;
        if (scope != null) {
            slot = models.size();
            models.add(null);
        }
        List<Interface> candidates = new ArrayList<>();
        if (sealed != null) {
            candidates.add(sealed);
        }
        for (String fragment : flat.fragments) {
            candidates.add(fragmentInterface(fragment));
        }
        Map<String, Entry> fixed = new LinkedHashMap<>();
        Map<String, TypeRef> concreteTypes = new LinkedHashMap<>();
        List<Names> implemented = new ArrayList<>();
        for (Interface candidate : candidates) {
            String problem = conflict(candidate, scopeType, flat, fixed, concreteTypes, candidate != sealed && !nesting);
            if (problem == null) {
                candidate.keys().forEach(fixed::putIfAbsent);
                if (candidate != sealed && !nesting) {
                    implemented.add(candidate.names());
                }
            } else if (scope == null) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.FRAGMENT_INTERFACE_SKIPPED, "The result model "
                        + names.simpleName() + " (" + origin + ") does not implement the interface " + candidate.names().simpleName()
                        + " of the fragment that it spreads: " + problem + " It keeps all the fields of the fragment.", null, origin));
            }
        }
        List<io.micronaut.graphql.tools.codegen.ir.Field> fields = new ArrayList<>();
        List<Pending> pending = new ArrayList<>();
        lowering.checkClientNames("fields", path, flat.groups.values().stream().map(group -> group.key).toList(), origin);
        for (Group group : flat.groups.values()) {
            Entry entry = fixed.get(group.key);
            Origin at = originOf(group.nodes.get(0), origin);
            FieldDefinition definition = definition(scopeType, group.fieldName);
            if (definition != null) {
                lowering.checkField("field", path, group.key, at);
            }
            TypeRef type;
            if (entry != null) {
                type = entry.type();
            } else {
                Names child = null;
                if (definition != null && composite(definition.getType())) {
                    child = childName(baseName(definition.getType()), childPrefix + capitalize(group.key), group.key, definition);
                    Pending below = new Pending(child, childPrefix + capitalize(group.key), baseName(definition.getType()), selections(group), at);
                    if (scope == null) {
                        pending.add(below);
                    } else {
                        derive(below);
                    }
                }
                if (child == null) {
                    type = concreteTypes.get(group.key);
                    if (type == null) {
                        type = fieldType(scopeType, group, definition, null);
                    }
                } else {
                    type = fieldType(scopeType, group, definition, child);
                }
            }
            fields.add(field(group, definition, type, at));
        }
        Names holder = holder(path, names, flat, fields, origin);
        List<Names> memberOf = new ArrayList<>();
        if (sealedNames != null) {
            (union ? memberOf : implemented).add(0, sealedNames);
        }
        ModelType model = new ModelType(names, Docs.NONE, fields, memberOf, implemented, List.of(), origin, holder);
        if (slot < 0) {
            models.add(model);
        } else {
            models.set(slot, model);
        }
        pending.forEach(this::derive);
        return model;
    }

    // the nested record that holds the fragments that a record spreads, with a component of the record for it; null when it spreads none or the
    // style has no holder
    private Names holder(String path, Names names, Flat flat, List<io.micronaut.graphql.tools.codegen.ir.Field> fields, Origin origin) {
        if (scope == null || flat.direct.isEmpty()) {
            return null;
        }
        String simple = names.simpleName().substring(names.simpleName().lastIndexOf('.') + 1);
        if (READER_TYPES.contains(simple)) {
            collision("The result model " + names.qualifiedName() + " (" + origin + ") spreads fragments, so it has the nested types "
                    + String.join(", ", READER_TYPES) + ", and its own name is one of them. Give the field an alias.", origin);
        }
        if (fields.stream().anyMatch(field -> field.name().equals(FRAGMENTS_COMPONENT))) {
            collision("The result model " + names.qualifiedName() + " (" + origin + ") spreads fragments, so it has the component "
                    + FRAGMENTS_COMPONENT + " for them, and a selection has the response key " + FRAGMENTS_COMPONENT + " as well. Give the field"
                    + " an alias.", origin);
        }
        Names holder = new Names(names.sdlName(), names.packageName(), names.simpleName() + "." + FRAGMENTS);
        register(holder, "fragments of the result model '" + path + "'", origin);
        fields.add(new io.micronaut.graphql.tools.codegen.ir.Field(FRAGMENTS_COMPONENT, FRAGMENTS_COMPONENT, new TypeRef.Reference(holder, false), false,
                List.of(), new Docs(HOLDER_FIELD_DOCS, null), List.of(), origin));
        holders.add(new Holder(holder, new ArrayList<>(flat.direct), path, origin));
        return holder;
    }

    // the holders of the records of the operation: each has one component for each fragment that its record spreads, and the type of a
    // component is the class of the fragment, shared by every operation
    private void fragmentRecords() {
        for (Holder holder : holders) {
            List<io.micronaut.graphql.tools.codegen.ir.Field> fields = new ArrayList<>();
            for (String fragment : holder.fragments()) {
                String name = Character.toString(Character.toLowerCase(fragment.codePointAt(0))) + fragment.substring(Character.charCount(fragment.codePointAt(0)));
                fields.add(new io.micronaut.graphql.tools.codegen.ir.Field(fragment, name,
                        new TypeRef.Reference(fragmentInterface(fragment).names(), false), false, List.of(), Docs.NONE, List.of(), holder.origin()));
            }
            lowering.checkClientNames("fragments", holder.path(), fields.stream().map(io.micronaut.graphql.tools.codegen.ir.Field::name).toList(),
                    holder.origin());
            models.add(new ModelType(holder.names(), new Docs(HOLDER_DOCS, null), fields, List.of(), List.of(), List.of(), holder.origin()));
        }
        holders.clear();
    }

    // why a record cannot implement an interface, or null when it can
    private String conflict(Interface candidate, String scopeType, Flat flat, Map<String, Entry> fixed, Map<String, TypeRef> concreteTypes,
                            boolean compareConcreteType) {
        for (Map.Entry<String, Entry> key : candidate.keys().entrySet()) {
            Group group = flat.groups.get(key.getKey());
            if (group == null) {
                return "it does not select the field " + key.getKey() + ".";
            }
            Entry known = fixed.get(key.getKey());
            Entry fragmentField = key.getValue();
            if (known != null && !known.type().equals(fragmentField.type())) {
                return "the field " + key.getKey() + " has another type in an interface that it implements.";
            }
            if (fragmentField.child() != null && !fragmentField.nodes().equals(group.nodes)) {
                return "the field " + key.getKey() + " also selects fields that the fragment does not, and a list of one selection is"
                        + " not a list of another.";
            }
            if (compareConcreteType && known == null) {
                FieldDefinition definition = definition(scopeType, group.fieldName);
                TypeRef concreteType = fragmentField.child() == null
                        ? concreteTypes.computeIfAbsent(group.key, ignored -> fieldType(scopeType, group, definition, null))
                        : fieldType(scopeType, group, definition, fragmentField.child());
                if (!sameTypeIgnoringNullability(fragmentField.type(), concreteType)) {
                    return "the field " + key.getKey() + " has a different type in the result model.";
                }
            }
        }
        return null;
    }

    private static boolean sameTypeIgnoringNullability(TypeRef left, TypeRef right) {
        if (left instanceof TypeRef.Builtin leftBuiltin && right instanceof TypeRef.Builtin rightBuiltin) {
            return leftBuiltin.scalar() == rightBuiltin.scalar();
        } else if (left instanceof TypeRef.Mapped leftMapped && right instanceof TypeRef.Mapped rightMapped) {
            return leftMapped.className().equals(rightMapped.className())
                    && Objects.equals(leftMapped.scalar(), rightMapped.scalar())
                    && Objects.equals(leftMapped.wire(), rightMapped.wire());
        } else if (left instanceof TypeRef.Reference leftReference && right instanceof TypeRef.Reference rightReference) {
            return leftReference.target().equals(rightReference.target());
        } else if (left instanceof TypeRef.ListOf leftList && right instanceof TypeRef.ListOf rightList) {
            return sameTypeIgnoringNullability(leftList.element(), rightList.element());
        }
        return false;
    }

    private io.micronaut.graphql.tools.codegen.ir.Field field(Group group, FieldDefinition definition, TypeRef type, Origin origin) {
        Docs docs = definition == null ? Docs.NONE : lowering.text().docs(definition, definition.getDescription(), definition.getDirectives());
        return new io.micronaut.graphql.tools.codegen.ir.Field(group.fieldName, group.key, type, false, List.of(), docs,
                directives(group.nodes.get(0)), origin);
    }

    private List<AppliedDirective> directives(Field field) {
        return lowering.text().directives(field.getDirectives());
    }

    // the type of a response key: the schema type with the nullability of the selection, and the generated type of a selection set
    private TypeRef fieldType(String scopeType, Group group, FieldDefinition definition, Names child) {
        TypeRef type;
        if (definition == null) {
            type = new TypeRef.Builtin(BuiltinScalar.STRING, false);
        } else {
            String where = "field '" + scopeType + "." + group.fieldName + "' selected at " + originOf(group.nodes.get(0), null);
            type = shape(definition.getType(), true, (typeName, nullable) -> isComposite(typeName)
                    ? new TypeRef.Reference(child, nullable)
                    : leaf(typeName, nullable, scopeType + "." + group.fieldName, where, originOf(group.nodes.get(0), null)));
        }
        return group.conditional ? nullable(type) : type;
    }

    private TypeRef leaf(String typeName, boolean nullable, String mappingKey, String where, Origin origin) {
        reach(typeName);
        return lowering.ref(TypeName.newTypeName(typeName).build(), nullable, mappingKey, where, origin);
    }

    // a selection set on an interface or a union: a sealed interface, a record for each object type that the selection singles out,
    // and a record for the others
    private void sealed(Pending pending) {
        MergedType type = schema.types.get(pending.typeName());
        boolean union = type.kind == Kind.UNION;
        String path = pending.path();
        Names names = pending.names();
        register(names, "sealed result model '" + path + "'", pending.origin());
        Flat abstractFlat = flatten(pending.sets(), pending.typeName());
        Map<String, Flat> variants = new LinkedHashMap<>();
        for (String variant : variants(pending.typeName(), pending.sets())) {
            variants.put(variant, flatten(pending.sets(), variant));
        }
        Map<String, Entry> keys = new LinkedHashMap<>();
        List<io.micronaut.graphql.tools.codegen.ir.Field> fields = new ArrayList<>();
        List<Pending> children = new ArrayList<>();
        for (Group group : abstractFlat.groups.values()) {
            FieldDefinition definition = definition(pending.typeName(), group.fieldName);
            boolean composite = definition != null && composite(definition.getType());
            // a list of the records of one selection is not a list of the records of another, so a field that a variant extends is not
            // declared on the interface
            if (composite && !variants.values().stream().allMatch(flat -> flat.groups.get(group.key) != null
                    && flat.groups.get(group.key).nodes.equals(group.nodes))) {
                continue;
            }
            Origin at = originOf(group.nodes.get(0), pending.origin());
            Names child = null;
            if (composite) {
                child = fragmentModelName(baseName(definition.getType()), path + capitalize(group.key));
                children.add(new Pending(child, path + capitalize(group.key), baseName(definition.getType()), selections(group), at));
            }
            TypeRef fieldType = fieldType(pending.typeName(), group, definition, child);
            keys.put(group.key, new Entry(fieldType, child, composite ? group.nodes : List.of()));
            fields.add(field(group, definition, fieldType, at));
        }
        Map<String, Names> memberNames = new LinkedHashMap<>();
        variants.keySet().forEach(variant -> memberNames.put(variant, fragmentModelName(variant, path + variant)));
        Names other = fragmentModelName(pending.typeName(), path + OTHER);
        List<Names> members = new ArrayList<>(memberNames.values());
        members.add(other);
        abstractTypes.add(new AbstractType(union ? AbstractType.Kind.UNION : AbstractType.Kind.INTERFACE, names, Docs.NONE, fields,
                List.of(), members, true, List.of(), pending.origin()));
        children.forEach(this::derive);
        Interface sealed = new Interface(names, keys, List.of());
        variants.forEach((variant, flat) -> record(path + variant, path + variant, variant, flat, memberNames.get(variant), sealed, names,
                union, pending.origin()));
        record(path + OTHER, path + OTHER, pending.typeName(), abstractFlat, other, sealed, names, union, pending.origin());
    }

    // an abstract selection below a request class: the interface takes the name of its selection, then come the types of its own fields,
    // one type for each type condition, named As and the type of the condition, in the order of the document, and one named As and the
    // abstract type for the rest. Each of them has the types of its fields of its own, so no field with a selection set is a field of the
    // interface. A fragment on an abstract type is such an interface itself (fragmentRoot): its members are made for each type condition,
    // and the object types that a condition names are read through it
    private Interface sealedNested(Pending pending, boolean fragmentRoot) {
        MergedType type = schema.types.get(pending.typeName());
        boolean union = type.kind == Kind.UNION;
        String path = pending.path();
        Names names = pending.names();
        register(names, fragmentRoot ? "fragment '" + path + "'" : "sealed result model '" + path + "'", pending.origin());
        int slot = abstractTypes.size();
        abstractTypes.add(null);
        Flat abstractFlat = flatten(pending.sets(), pending.typeName());
        List<Member> variants = fragmentRoot ? conditionMembers(pending) : selectionMembers(pending);
        Map<String, Entry> keys = new LinkedHashMap<>();
        List<io.micronaut.graphql.tools.codegen.ir.Field> fields = new ArrayList<>();
        for (Group group : abstractFlat.groups.values()) {
            FieldDefinition definition = definition(pending.typeName(), group.fieldName);
            Origin at = originOf(group.nodes.get(0), pending.origin());
            if (definition != null && composite(definition.getType())) {
                derive(new Pending(childName(baseName(definition.getType()), path + capitalize(group.key), group.key, definition),
                        path + capitalize(group.key), baseName(definition.getType()), selections(group), at));
                continue;
            }
            TypeRef fieldType = fieldType(pending.typeName(), group, definition, null);
            keys.put(group.key, new Entry(fieldType, null, List.of()));
            fields.add(field(group, definition, fieldType, at));
        }
        Interface sealed = new Interface(names, keys, fragmentRoot ? fields : List.of());
        List<Names> members = new ArrayList<>();
        String outer = ambient;
        ambient = pending.typeName();
        try {
            for (Member variant : variants) {
                Names member = nestedType(variant.type(), AS + variant.type());
                // a name of the reply for each object type that is read as the member: the records that a condition on an interface reads
                variant.concrete().forEach(concrete -> members.add(new Names(concrete, member.packageName(), member.simpleName())));
                if (variant.concrete().isEmpty()) {
                    members.add(member);
                }
                Flat memberFlat = flatten(pending.sets(), variant.type(), pending.typeName());
                record(path + variant.type(), path + variant.type(), variant.type(), memberFlat, member, sealed, names, union, pending.origin());
            }
            Names other = nestedType(pending.typeName(), AS + pending.typeName());
            members.add(other);
            record(path + OTHER, path + OTHER, pending.typeName(), abstractFlat, other, sealed, names, union, pending.origin());
        } finally {
            ambient = outer;
        }
        abstractTypes.set(slot, new AbstractType(union ? AbstractType.Kind.UNION : AbstractType.Kind.INTERFACE, names,
                fragmentRoot ? new Docs(FRAGMENT_CLASS_DOCS, null) : Docs.NONE, fields, List.of(), members, true, List.of(), pending.origin()));
        return sealed;
    }

    private static List<Member> objectMembers(List<String> variants) {
        return variants.stream().map(variant -> new Member(variant, List.of(variant))).toList();
    }

    // the members of a fragment on an abstract type: one for each type condition, in the order of the document, as the legacy generator
    // names them. An object type is read as the member of its own condition, and else as the first condition that names it, so a condition
    // on an interface is a member of its own for the object types that no condition of theirs singles out
    private List<Member> conditionMembers(Pending pending) {
        Set<String> conditions = new LinkedHashSet<>();
        for (Sub sub : pending.sets()) {
            conditions(sub.set(), pending.typeName(), conditions, new HashSet<>());
        }
        List<String> possible = possible(pending.typeName());
        conditions.removeIf(condition -> possible(condition).stream().noneMatch(possible::contains));
        Map<String, List<String>> assigned = new LinkedHashMap<>();
        conditions.forEach(condition -> assigned.put(condition, new ArrayList<>()));
        for (String concrete : possible) {
            String target = conditions.contains(concrete) ? concrete
                    : conditions.stream().filter(condition -> possible(condition).contains(concrete)).findFirst().orElse(null);
            if (target != null) {
                assigned.get(target).add(concrete);
            }
        }
        return assigned.entrySet().stream().map(entry -> new Member(entry.getKey(), entry.getValue())).toList();
    }

    // the members of an abstract selection: one for each object type that a condition singles out, as before, and one for each inline
    // condition on an interface or a union, which reads the object types that no condition of theirs singles out, as the legacy generator
    // names them
    private List<Member> selectionMembers(Pending pending) {
        List<Member> objects = objectMembers(inDocumentOrder(variants(pending.typeName(), pending.sets()), pending));
        Set<String> inline = new LinkedHashSet<>();
        for (Sub sub : pending.sets()) {
            inlineConditions(sub.set(), pending.typeName(), inline);
        }
        inline.removeIf(condition -> schema.types.get(condition).kind == Kind.OBJECT);
        if (inline.isEmpty()) {
            return objects;
        }
        Set<String> singled = new LinkedHashSet<>();
        Set<String> all = new LinkedHashSet<>();
        for (Sub sub : pending.sets()) {
            inlineConditions(sub.set(), pending.typeName(), all);
        }
        all.stream().filter(condition -> schema.types.get(condition).kind == Kind.OBJECT).forEach(singled::add);
        // an object type that a named fragment singles out keeps a member of its own, as conditions() reads it: a condition on an
        // interface below a named fragment is a part of the fragment, not a member of the selection
        Set<String> abstractConditions = new LinkedHashSet<>(all);
        for (Sub sub : pending.sets()) {
            Set<String> spread = new LinkedHashSet<>();
            conditions(sub.set(), pending.typeName(), spread, new HashSet<>());
            spread.stream().filter(condition -> schema.types.get(condition) != null).forEach(condition -> {
                if (schema.types.get(condition).kind == Kind.OBJECT) {
                    singled.add(condition);
                } else {
                    abstractConditions.add(condition);
                }
            });
        }
        // an object type that two conditions on abstract types name, inline or in a named fragment, cannot be read as one of them
        // without the fields of the other, and one that has a mapping for a field of its own would lose it: it keeps a member of its
        // own, which has the fields of both
        Set<String> overlapped = new HashSet<>();
        for (String type : possible(pending.typeName())) {
            if (!singled.contains(type) && (lowering.mapsFieldOf(type) || abstractConditions.stream()
                    .filter(condition -> !singled.contains(condition)).filter(condition -> possible(condition).contains(type)).count() > 1)) {
                overlapped.add(type);
            }
        }
        singled.addAll(overlapped);
        List<Member> members = new ArrayList<>();
        Set<String> covered = new HashSet<>();
        for (String condition : all) {
            if (singled.contains(condition)) {
                if (covered.add(condition)) {
                    members.add(new Member(condition, List.of(condition)));
                }
                continue;
            }
            List<String> reads = possible(condition).stream().filter(possible(pending.typeName())::contains)
                    .filter(concrete -> !singled.contains(concrete) && covered.add(concrete)).toList();
            if (reads.isEmpty() && (possible(condition).stream().noneMatch(possible(pending.typeName())::contains)
                    || overlapped.containsAll(possible(condition).stream().filter(possible(pending.typeName())::contains).toList()))) {
                continue;
            }
            members.add(new Member(condition, reads));
        }
        for (Member object : objects) {
            if (covered.add(object.type())) {
                members.add(object);
            }
        }
        return members;
    }

    private void inlineConditions(SelectionSet set, String scope, Set<String> found) {
        for (Selection<?> selection : set.getSelections()) {
            if (selection instanceof InlineFragment fragment) {
                if (fragment.getTypeCondition() != null && !applies(fragment.getTypeCondition().getName(), scope)
                        && schema.types.get(fragment.getTypeCondition().getName()) != null) {
                    found.add(fragment.getTypeCondition().getName());
                }
                inlineConditions(fragment.getSelectionSet(), scope, found);
            }
        }
    }

    // the object types of an abstract selection in the order of the first type condition that singles them out
    private List<String> inDocumentOrder(List<String> variants, Pending pending) {
        Set<String> conditions = new LinkedHashSet<>();
        for (Sub sub : pending.sets()) {
            conditions(sub.set(), pending.typeName(), conditions, new HashSet<>());
        }
        List<String> ordered = new ArrayList<>(variants);
        ordered.sort(Comparator.comparingInt(variant -> {
            int index = 0;
            for (String condition : conditions) {
                if (possible(condition).contains(variant)) {
                    break;
                }
                index++;
            }
            return index;
        }));
        return ordered;
    }

    private void derive(Pending pending) {
        MergedType type = schema.types.get(pending.typeName());
        if (type.kind == Kind.OBJECT || scope != null && variants(pending.typeName(), pending.sets()).isEmpty()) {
            Flat flat = flatten(pending.sets(), pending.typeName());
            record(pending.path(), pending.path(), pending.typeName(), flat, pending.names(), null, null, false, pending.origin());
        } else if (scope != null) {
            sealedNested(pending, false);
        } else {
            sealed(pending);
        }
    }

    // the shape of a fragment, made once: its fields with the types that the fragment's own type gives them. A nested style makes the
    // fragment a class of its own, shared by every operation; the other styles make an interface
    private Interface fragmentInterface(String name) {
        Interface known = fragmentInterfaces.get(name);
        if (known != null) {
            return known;
        }
        Scope outer = scope;
        String outerHome = home;
        String outerFragment = fragmentOwner;
        home = fragmentPackage;
        try {
            if (nesting) {
                return newFragmentClass(name);
            }
            scope = null;
            fragmentOwner = name;
            return newFragmentInterface(name);
        } finally {
            scope = outer;
            home = outerHome;
            fragmentOwner = outerFragment;
        }
    }

    // a fragment as a class of its own in the fragment package: the record of its selection, with the nested types of the selection named as
    // those of a request class, and a nested holder where it spreads fragments itself
    private Interface newFragmentClass(String name) {
        FragmentDefinition fragment = canonical.get(name);
        io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition node = fragmentNode(name);
        fragmentNodes.put(name, node);
        Names names = node.names();
        MergedType condition = schema.types.get(node.typeCondition());
        if (condition != null && (condition.kind == Kind.INTERFACE || condition.kind == Kind.UNION)
                && !variants(node.typeCondition(), List.of(new Sub(fragment.getSelectionSet(), false))).isEmpty()) {
            return newSealedFragment(name, fragment, node);
        }
        Flat flat = flatten(List.of(new Sub(fragment.getSelectionSet(), false)), node.typeCondition());
        // a fragment that spreads fragments is a record with the nested types of its holder and decoder, which the types of its selections
        // share the class with, so their names are taken
        Set<String> taken = new HashSet<>(List.of(names.simpleName()));
        if (!flat.direct.isEmpty()) {
            taken.addAll(READER_TYPES);
        }
        scope = new Scope(names, taken);
        ModelType model = record(name, name, node.typeCondition(), flat, names, null, null, false, node.origin());
        ModelType documented = new ModelType(names, new Docs(FRAGMENT_CLASS_DOCS, null), model.fields(), model.memberOf(), model.implemented(),
                model.directives(), model.origin(), model.fragments());
        models.set(models.indexOf(model), documented);
        Map<String, Entry> keys = new LinkedHashMap<>();
        int index = 0;
        for (Group group : flat.groups.values()) {
            io.micronaut.graphql.tools.codegen.ir.Field field = model.fields().get(index++);
            FieldDefinition definition = definition(node.typeCondition(), group.fieldName);
            boolean composite = definition != null && composite(definition.getType());
            keys.put(group.key, new Entry(field.type(), composite ? child(field.type()) : null, composite ? group.nodes : List.of()));
        }
        Interface created = new Interface(names, keys, model.fields());
        fragmentInterfaces.put(name, created);
        return created;
    }

    // a fragment on an interface or a union with type-specific selections: a sealed interface of the fragment package that the fragment
    // name gives, with a member for each type condition, read through __typename
    private Interface newSealedFragment(String name, FragmentDefinition fragment, io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition node) {
        Names root = new Names(node.typeCondition(), node.names().packageName(), node.names().simpleName());
        Set<String> taken = new HashSet<>(List.of(root.simpleName()));
        taken.add(READER);
        taken.add(READER + "1");
        scope = new Scope(root, taken);
        Interface created = sealedNested(new Pending(root, name, node.typeCondition(), List.of(new Sub(fragment.getSelectionSet(), false)),
                node.origin()), true);
        fragmentInterfaces.put(name, created);
        return created;
    }

    // the generated type of a selection set that a field type is, or is a list of, or null for a leaf
    private static Names child(TypeRef type) {
        return type instanceof TypeRef.ListOf list ? child(list.element()) : type instanceof TypeRef.Reference reference ? reference.target() : null;
    }

    private Interface newFragmentInterface(String name) {
        FragmentDefinition fragment = canonical.get(name);
        io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition node = fragmentNode(name);
        fragmentNodes.put(name, node);
        Names names = node.names();
        String condition = node.typeCondition();
        register(names, "interface of the fragment '" + name + "'", node.origin());
        Flat flat = flatten(List.of(new Sub(fragment.getSelectionSet(), false)), condition);
        Map<String, Entry> keys = new LinkedHashMap<>();
        List<io.micronaut.graphql.tools.codegen.ir.Field> fields = new ArrayList<>();
        List<Pending> pending = new ArrayList<>();
        lowering.checkClientNames("fields", "fragment " + name, flat.groups.values().stream().map(group -> group.key).toList(), node.origin());
        for (Group group : flat.groups.values()) {
            FieldDefinition definition = definition(condition, group.fieldName);
            Origin at = originOf(group.nodes.get(0), node.origin());
            boolean composite = definition != null && composite(definition.getType());
            Names child = null;
            if (composite) {
                child = fragmentModelName(baseName(definition.getType()), name + capitalize(group.key));
                pending.add(new Pending(child, name + capitalize(group.key), baseName(definition.getType()), selections(group), at));
            }
            TypeRef type = fieldType(condition, group, definition, child);
            keys.put(group.key, new Entry(type, child, composite ? group.nodes : List.of()));
            fields.add(field(group, definition, type, at));
        }
        Interface created = new Interface(names, keys, fields);
        fragmentInterfaces.put(name, created);
        abstractTypes.add(new AbstractType(AbstractType.Kind.INTERFACE, names, Docs.NONE, fields, List.of(), List.of(), false, List.of(),
                node.origin()));
        pending.forEach(this::derive);
        return created;
    }

    // ----- walking a selection

    private Flat flatten(List<Sub> sets, String scope) {
        return flatten(sets, scope, null);
    }

    // root: the abstract type of a fragment whose member is walked; what applies to the root applies to the member, which is a value of it
    private Flat flatten(List<Sub> sets, String scope, String root) {
        String outer = rootScope;
        rootScope = root;
        try {
            Flat flat = new Flat();
            for (Sub sub : sets) {
                walk(sub.set(), scope, sub.conditional(), flat, new HashSet<>(), new HashSet<>());
            }
            return flat;
        } finally {
            rootScope = outer;
        }
    }

    private void walk(SelectionSet set, String scope, boolean conditional, Flat flat, Set<String> active, Set<String> expanded) {
        for (Selection<?> selection : set.getSelections()) {
            if (selection instanceof Field field) {
                Group group = flat.groups.computeIfAbsent(field.getResultKey(), key -> new Group(key, field.getName()));
                boolean removable = conditional || conditional(field.getDirectives());
                int known = -1;
                for (int i = 0; i < group.nodes.size(); i++) {
                    if (group.nodes.get(i) == field) {
                        known = i;
                    }
                }
                if (known < 0) {
                    group.nodes.add(field);
                    group.removable.add(removable);
                } else {
                    group.removable.set(known, group.removable.get(known) && removable);
                }
                group.conditional &= removable;
            } else if (selection instanceof InlineFragment fragment) {
                String condition = fragment.getTypeCondition() == null ? null : fragment.getTypeCondition().getName();
                if (condition == null || applies(condition, scope)) {
                    walk(fragment.getSelectionSet(), scope, conditional || conditional(fragment.getDirectives()), flat, active, expanded);
                }
            } else if (selection instanceof FragmentSpread spread) {
                FragmentDefinition fragment = canonical.get(spread.getName());
                if (fragment != null && applies(fragment.getTypeCondition().getName(), scope) && active.add(spread.getName())) {
                    boolean skipped = conditional || conditional(spread.getDirectives());
                    if (!skipped) {
                        flat.fragments.add(spread.getName());
                        if (active.size() == 1) {
                            flat.direct.add(spread.getName());
                        }
                    }
                    // a fragment that two spreads reach is walked once for each state of the condition: its fields, and the conditions that
                    // they get, do not change by a second walk, and a deep chain of fragments that spread each other twice is not exponential
                    if (expanded.add(spread.getName() + "|" + skipped)) {
                        walk(fragment.getSelectionSet(), scope, skipped, flat, active, expanded);
                    }
                    active.remove(spread.getName());
                }
            }
        }
    }

    // the object types of an abstract selection that a type condition singles out, in schema order
    private List<String> variants(String scope, List<Sub> sets) {
        Set<String> conditions = new LinkedHashSet<>();
        for (Sub sub : sets) {
            conditions(sub.set(), scope, conditions, new HashSet<>());
        }
        List<String> variants = new ArrayList<>();
        for (String type : possible(scope)) {
            if (conditions.stream().anyMatch(condition -> possible(condition).contains(type))) {
                variants.add(type);
            }
        }
        return variants;
    }

    private void conditions(SelectionSet set, String scope, Set<String> found, Set<String> seen) {
        for (Selection<?> selection : set.getSelections()) {
            if (selection instanceof InlineFragment fragment) {
                if (fragment.getTypeCondition() != null && !applies(fragment.getTypeCondition().getName(), scope)) {
                    found.add(fragment.getTypeCondition().getName());
                }
                conditions(fragment.getSelectionSet(), scope, found, seen);
            } else if (selection instanceof FragmentSpread spread && seen.add(spread.getName())) {
                FragmentDefinition fragment = canonical.get(spread.getName());
                if (fragment != null) {
                    if (!applies(fragment.getTypeCondition().getName(), scope)) {
                        found.add(fragment.getTypeCondition().getName());
                    }
                    conditions(fragment.getSelectionSet(), scope, found, seen);
                }
            }
        }
    }

    // the selections below a response key. The object below is merged from every occurrence of the key, and an occurrence that can be
    // removed contributes fields that can be missing from it, unless it is the only occurrence: the object then exists exactly when its
    // fields do
    private static List<Sub> selections(Group group) {
        List<Sub> sets = new ArrayList<>();
        for (int i = 0; i < group.nodes.size(); i++) {
            if (group.nodes.get(i).getSelectionSet() != null) {
                sets.add(new Sub(group.nodes.get(i).getSelectionSet(), group.nodes.size() > 1 && group.removable.get(i)));
            }
        }
        return sets;
    }

    private static boolean conditional(List<Directive> directives) {
        return directives.stream().anyMatch(directive -> directive.getName().equals(SKIP) || directive.getName().equals(INCLUDE));
    }

    // ----- types of the schema

    private boolean applies(String condition, String scope) {
        return condition.equals(scope) || supertypes(scope).contains(condition)
                || rootScope != null && (condition.equals(rootScope) || supertypes(rootScope).contains(condition));
    }

    // the interfaces that a type implements, directly or through other interfaces, and the unions that list it
    private Set<String> supertypes(String name) {
        Set<String> known = supertypes.get(name);
        if (known != null) {
            return known;
        }
        Set<String> found = new LinkedHashSet<>();
        Deque<String> work = new ArrayDeque<>();
        work.push(name);
        while (!work.isEmpty()) {
            MergedType type = schema.types.get(work.pop());
            if (type != null && (type.kind == Kind.OBJECT || type.kind == Kind.INTERFACE)) {
                for (String implemented : type.implemented) {
                    if (found.add(implemented)) {
                        work.push(implemented);
                    }
                }
            }
        }
        MergedType type = schema.types.get(name);
        if (type != null && type.kind == Kind.OBJECT) {
            schema.types.values().stream().filter(it -> it.kind == Kind.UNION && it.members.contains(name))
                    .forEach(it -> found.add(it.name));
        }
        supertypes.put(name, found);
        return found;
    }

    // the object types that a type can be at run time, in schema order
    private List<String> possible(String name) {
        MergedType type = schema.types.get(name);
        List<String> found = new ArrayList<>();
        if (type == null) {
            return found;
        }
        if (type.kind == Kind.OBJECT) {
            found.add(name);
        } else if (type.kind == Kind.INTERFACE) {
            schema.types.values().stream().filter(it -> it.kind == Kind.OBJECT && supertypes(it.name).contains(name))
                    .forEach(it -> found.add(it.name));
        } else if (type.kind == Kind.UNION) {
            type.members.stream().filter(it -> schema.types.get(it) != null && schema.types.get(it).kind == Kind.OBJECT).forEach(found::add);
        }
        return found;
    }

    // the field of an object type or an interface, or null for __typename
    private FieldDefinition definition(String typeName, String fieldName) {
        MergedType type = schema.types.get(typeName);
        if (type == null || fieldName.equals(OperationAssembler.TYPENAME)) {
            return null;
        }
        for (FieldDefinition field : type.fields) {
            if (field.getName().equals(fieldName)) {
                return field;
            }
        }
        // a member of a fragment on an abstract type that is made for an interface which does not have a field of the fragment's own type
        return ambient != null && !ambient.equals(typeName) ? definition(ambient, fieldName) : null;
    }

    private boolean isComposite(String typeName) {
        MergedType type = schema.types.get(typeName);
        return type != null && (type.kind == Kind.OBJECT || type.kind == Kind.INTERFACE || type.kind == Kind.UNION);
    }

    private boolean composite(Type<?> type) {
        return isComposite(baseName(type));
    }

    private static String baseName(Type<?> type) {
        if (type instanceof NonNullType nonNull) {
            return baseName(nonNull.getType());
        } else if (type instanceof ListType list) {
            return baseName(list.getType());
        }
        return ((TypeName) type).getName();
    }

    private static TypeRef shape(Type<?> type, boolean nullable, Leaf leaf) {
        if (type instanceof NonNullType nonNull) {
            return shape(nonNull.getType(), false, leaf);
        } else if (type instanceof ListType list) {
            return new TypeRef.ListOf(shape(list.getType(), true, leaf), nullable);
        }
        return leaf.make(((TypeName) type).getName(), nullable);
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

    // ----- names

    private Names named(String sdlName, String path) {
        return named(sdlName, path, home);
    }

    private Names named(String sdlName, String path, String packageName) {
        return new Names(sdlName, packageName, options.typeNamePrefix() + path + options.typeNameSuffix());
    }

    private Names fragmentModelName(String sdlName, String path) {
        if (fragmentOwner == null) {
            return named(sdlName, path);
        }
        if (!renamedFragmentModels.isEmpty()) {
            return named(sdlName, renamedFragmentModels.getOrDefault(new FragmentModel(fragmentOwner, path), path));
        }
        fragmentModels.computeIfAbsent(path.toLowerCase(Locale.ROOT), ignored -> new ArrayList<>(1))
                .add(new FragmentModel(fragmentOwner, path));
        return named(sdlName, path);
    }

    Map<FragmentModel, String> fragmentModelRenames(Stream<String> occupiedNames) {
        Set<FragmentModel> colliding = new HashSet<>();
        fragmentModels.forEach((path, models) -> {
            if (fragmentPaths.contains(path)) {
                colliding.addAll(models);
            } else if (models.size() > 1 && models.stream().map(FragmentModel::fragment).distinct().count() == models.size()) {
                // Each model has a distinct owner. The first fragment keeps the original name.
                models.stream().sorted(FRAGMENT_MODEL_ORDER).skip(1).forEach(colliding::add);
            }
        });
        if (colliding.isEmpty()) {
            return Map.of();
        }
        Set<String> occupied = occupiedNames.collect(Collectors.toCollection(HashSet::new));
        if (options.generateInterface()) {
            occupied.add((options.packageName() + "." + options.clientInterface()).toLowerCase(Locale.ROOT));
        }
        if (options.generateClientClass()) {
            occupied.add((options.packageName() + "." + options.effectiveClientClass()).toLowerCase(Locale.ROOT));
        }
        Map<FragmentModel, String> renames = new HashMap<>();
        List<FragmentModel> ordered = colliding.stream().sorted(FRAGMENT_MODEL_ORDER).toList();
        for (FragmentModel model : ordered) {
            int counter = 1;
            String path;
            do {
                path = model.path() + counter++;
            } while (!occupied.add(named(model.fragment(), path, fragmentPackage).qualifiedName().toLowerCase(Locale.ROOT)));
            renames.put(model, path);
        }
        return renames;
    }

    // a type of the operation in a nested style: a nested type of the request class
    private Names nestedName(String sdlName, String simple) {
        Names request = scope.request();
        return new Names(sdlName, request.packageName(), request.simpleName() + "." + simple);
    }

    // a type of the operation in a nested style that gets the name of its selection: the names that the operation has taken so far, the
    // names of its request class, its variables and its builder among them, are told apart by a counter, in the order of the document
    private Names nestedType(String sdlName, String base) {
        String simple = base;
        for (int counter = 1; !scope.taken().add(simple); counter++) {
            simple = base + counter;
        }
        return nestedName(sdlName, simple);
    }

    // the type of a selection that has a selection set: below a request class, the name of its response key
    private Names childName(String sdlName, String path, String key, FieldDefinition definition) {
        return scope == null ? fragmentModelName(sdlName, path) : nestedType(sdlName, LegacyNames.typeName(key, isList(definition.getType())));
    }

    private static boolean isList(Type<?> type) {
        return type instanceof NonNullType nonNull ? isList(nonNull.getType()) : type instanceof ListType;
    }

    private void register(Names names, String description, Origin origin) {
        lowering.unit(names.packageName(), names.simpleName(), description, origin);
    }

    private static String capitalize(String name) {
        int first = name.codePointAt(0);
        return new StringBuilder().appendCodePoint(Character.toUpperCase(first)).append(name, Character.charCount(first), name.length())
                .toString();
    }

    private static Origin originOf(Node<?> node, Origin fallback) {
        return node.getSourceLocation() == null && fallback != null ? fallback : SchemaLoader.origin(node);
    }

    // ----- the enums, scalars and inputs that an operation reaches

    private void reach(String typeName) {
        MergedType type = schema.types.get(typeName);
        if (type != null && (type.kind == Kind.ENUM || type.kind == Kind.SCALAR || type.kind == Kind.INPUT)) {
            reached.add(typeName);
        }
    }

    private void closeInputs() {
        Deque<String> work = new ArrayDeque<>(reached);
        while (!work.isEmpty()) {
            MergedType type = schema.types.get(work.pop());
            if (type != null && type.kind == Kind.INPUT) {
                for (graphql.language.InputValueDefinition field : type.inputFields) {
                    String target = baseName(field.getType());
                    MergedType targetType = schema.types.get(target);
                    if (targetType != null && reached.add(target)) {
                        work.push(target);
                    }
                }
            }
        }
    }

    /**
     * What client mode lowered.
     *
     * @param operations    the operations in the order of their documents
     * @param fragments     the fragments that the operations use, by name
     * @param models        the result records
     * @param abstractTypes the sealed interfaces of the abstract selections and the interfaces of the fragments
     * @param reached       the names of the schema types that an operation reaches: its variables, the input objects below them, and
     *                      the enums and scalars that a selection or an input reads
     */
    record Result(List<OperationDocument> operations, List<io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition> fragments,
                  List<ModelType> models, List<AbstractType> abstractTypes, Set<String> reached) {
    }

    record FragmentModel(String fragment, String path) {
    }

    // what an interface says about a response key: its type, the generated type of its selection, and the nodes of that selection
    private record Entry(TypeRef type, Names child, List<Field> nodes) {
    }

    private record Interface(Names names, Map<String, Entry> keys, List<io.micronaut.graphql.tools.codegen.ir.Field> fields) {
    }

    // a record that spreads fragments: the record of its holder, the fragments it holds in the order of the document
    private record Holder(Names names, List<String> fragments, String path, Origin origin) {
    }

    // one member of an abstract selection: the type of its condition, and the object types that are read as it
    private record Member(String type, List<String> concrete) {
    }

    private record Scope(Names request, Set<String> taken) {
    }

    private record Pending(Names names, String path, String typeName, List<Sub> sets, Origin origin) {
    }

    // a selection set and whether skip or include can remove it from the response
    private record Sub(SelectionSet set, boolean conditional) {
    }

    private static final class Group {
        final String key;
        final String fieldName;
        final List<Field> nodes = new ArrayList<>();
        // for each node, whether skip or include can remove it, on the field or on a fragment around it
        final List<Boolean> removable = new ArrayList<>();
        boolean conditional = true;

        Group(String key, String fieldName) {
            this.key = key;
            this.fieldName = fieldName;
        }
    }

    private static final class Flat {
        final Map<String, Group> groups = new LinkedHashMap<>();
        final Set<String> fragments = new LinkedHashSet<>();
        // the fragments that the selection spreads itself, not through another fragment
        final Set<String> direct = new LinkedHashSet<>();
    }

    private interface Leaf {
        TypeRef make(String typeName, boolean nullable);
    }
}

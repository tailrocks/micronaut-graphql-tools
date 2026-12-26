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
package io.micronaut.graphql.tools.codegen;

import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.EnumType;
import io.micronaut.graphql.tools.codegen.ir.EnumValue;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.InputField;
import io.micronaut.graphql.tools.codegen.ir.InputType;
import io.micronaut.graphql.tools.codegen.ir.Ir;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.ScalarType;
import io.micronaut.graphql.tools.codegen.ir.client.FragmentDefinition;
import io.micronaut.graphql.tools.codegen.ir.client.InlineFragment;
import io.micronaut.graphql.tools.codegen.ir.client.OperationDocument;
import io.micronaut.graphql.tools.codegen.ir.client.Payload;
import io.micronaut.graphql.tools.codegen.ir.client.SelectedField;
import io.micronaut.graphql.tools.codegen.ir.client.SelectionSet;
import io.micronaut.graphql.tools.codegen.ir.client.Variable;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.Operation;
import io.micronaut.graphql.tools.codegen.ir.shared.Presence;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.schema.ClientIdentifiers;
import io.micronaut.sourcegen.javapoet.AnnotationSpec;
import io.micronaut.sourcegen.javapoet.ClassName;
import io.micronaut.sourcegen.javapoet.CodeBlock;
import io.micronaut.sourcegen.javapoet.FieldSpec;
import io.micronaut.sourcegen.javapoet.MethodSpec;
import io.micronaut.sourcegen.javapoet.ParameterSpec;
import io.micronaut.sourcegen.javapoet.ParameterizedTypeName;
import io.micronaut.sourcegen.javapoet.TypeName;
import io.micronaut.sourcegen.javapoet.TypeSpec;
import io.micronaut.sourcegen.javapoet.TypeVariableName;
import io.micronaut.sourcegen.javapoet.WildcardTypeName;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The emitter of the client models, the Java output of client mode. For each operation it writes a request class and a variables
 * record; it writes the result records, the sealed interfaces of the abstract selections, the interfaces of the fragments, and the
 * enums and input records that the operations reach. Every type is in the package that the IR names, and each package gets a
 * {@code package-info.java}. The types are serdeable, nullability is the annotation of the {@code nullableAnnotation} option, and
 * nothing in the output sends a request: the request class describes an operation and does not execute it.
 */
final class ClientEmitter implements Emitter {

    private static final String JACKSON = "com.fasterxml.jackson.annotation";
    private static final ClassName SERDEABLE = ClassName.get("io.micronaut.serde.annotation", "Serdeable");
    private static final ClassName SERIALIZABLE = ClassName.get("io.micronaut.serde.annotation", "Serdeable", "Serializable");
    private static final ClassName DESERIALIZABLE = ClassName.get("io.micronaut.serde.annotation", "Serdeable", "Deserializable");
    private static final ClassName JSON_TYPE_INFO = ClassName.get(JACKSON, "JsonTypeInfo");
    private static final ClassName JSON_TYPE_INFO_ID = ClassName.get(JACKSON, "JsonTypeInfo", "Id");
    private static final ClassName JSON_PROPERTY = ClassName.get(JACKSON, "JsonProperty");
    private static final ClassName JSON_IGNORE = ClassName.get(JACKSON, "JsonIgnore");
    private static final ClassName JSON_IGNORE_PROPERTIES = ClassName.get(JACKSON, "JsonIgnoreProperties");
    private static final ClassName NON_NULL = ClassName.get("io.micronaut.core.annotation", "NonNull");
    private static final ClassName JSON_MAPPER = ClassName.get("io.micronaut.json", "JsonMapper");
    private static final ClassName FRAGMENT_READS = ClassName.get("io.micronaut.graphql.tools.client.internal", "FragmentReads");
    private static final ClassName FRAGMENT_SCOPE = ClassName.get("io.micronaut.graphql.tools.client.internal", "FragmentReads", "Scope");
    private static final ClassName JSON_NODE = ClassName.get("io.micronaut.json.tree", "JsonNode");
    private static final ClassName GRAPHQL_VARIABLE = ClassName.get("io.micronaut.graphql.tools.client.annotation", "GraphQLVariable");
    private static final ClassName JSON_INCLUDE = ClassName.get(JACKSON, "JsonInclude");
    private static final ClassName JSON_INCLUDE_VALUE = ClassName.get(JACKSON, "JsonInclude", "Include");
    private static final ClassName INPUT_VALUE = ClassName.get("io.micronaut.graphql.tools.client", "InputValue");
    private static final ClassName JSON_SUB_TYPES = ClassName.get(JACKSON, "JsonSubTypes");
    private static final ClassName JSON_SUB_TYPE = ClassName.get(JACKSON, "JsonSubTypes", "Type");
    private static final ClassName GRAPHQL_CLIENT = ClassName.get("io.micronaut.graphql.tools.client.annotation", "GraphQLClient");
    private static final ClassName GRAPHQL_OPERATION = ClassName.get("io.micronaut.graphql.tools.client.annotation", "GraphQLOperation");
    private static final ClassName GRAPHQL_HTTP_CLIENT = ClassName.get("io.micronaut.graphql.tools.client", "GraphQLHttpClient");
    private static final ClassName GRAPHQL_RESPONSE = ClassName.get("io.micronaut.graphql.tools.client", "GraphQLResponse");
    private static final ClassName COMPLETABLE_FUTURE = ClassName.get(java.util.concurrent.CompletableFuture.class);
    private static final String CLIENT_CLASS_DATA = "dataOf";
    private static final ClassName COMPLETION_EXCEPTION = ClassName.get(java.util.concurrent.CompletionException.class);
    private static final ClassName SINGLETON = ClassName.get("jakarta.inject", "Singleton");
    private static final ClassName DESERIALIZER = ClassName.get("io.micronaut.serde", "Deserializer");
    private static final ClassName DECODER = ClassName.get("io.micronaut.serde", "Decoder");
    private static final ClassName DECODER_CONTEXT = ClassName.get("io.micronaut.serde", "Deserializer", "DecoderContext");
    private static final ClassName JSON_ENUM_DEFAULT = ClassName.get(JACKSON, "JsonEnumDefaultValue");
    private static final ClassName ARGUMENT = ClassName.get("io.micronaut.core.type", "Argument");
    private static final ClassName OPERATION_TYPE = ClassName.get("io.micronaut.graphql.tools.client", "OperationType");
    private static final ClassName OTHER_TYPE = ClassName.get("io.micronaut.graphql.tools.client", "OtherType");
    private static final ClassName OPERATION_DESCRIPTOR = ClassName.get("io.micronaut.graphql.tools.client", "OperationDescriptor");
    private static final ClassName OBJECTS = ClassName.get(java.util.Objects.class);
    private static final String TYPENAME = "__typename";
    private static final String UNKNOWN = "UNKNOWN__";
    private static final String LEGACY_UNKNOWN = "$UNKNOWN";
    private static final String FALLBACK = "Fallback";
    private static final ClassName SCALAR_CODEC = ClassName.get("io.micronaut.graphql.tools.client", "ScalarCodec");
    private static final String WIRE = "Wire";
    private static final String READER = "Reader";

    @Override
    public Language getLanguage() {
        return Language.JAVA;
    }

    @Override
    public List<GeneratedFile> emit(Ir ir, Options options) {
        return emit(ir, options, null);
    }

    List<GeneratedFile> emit(Ir ir, Options options, JavaLangCollisions collisions) {
        Emission emission = new Emission(ir, options, collisions);
        return emission.run();
    }

    private record Declared(Names names, TypeSpec.Builder spec, boolean explicitJavaLangImports) {

        boolean nested() {
            return names.simpleName().indexOf('.') >= 0;
        }
    }

    private static final class Emission {

        private final Ir ir;
        private final Options options;
        private final JavaLangCollisions collisions;
        private final JavaTypes types;
        private final Map<String, Declared> specs = new LinkedHashMap<>();
        private final List<GeneratedFile> files = new ArrayList<>();
        private final Set<String> packages = new TreeSet<>();
        private final Set<String> permitted = new HashSet<>();
        private final Set<String> interfaces = new HashSet<>();
        private final Set<String> others = new HashSet<>();
        private final Map<String, FragmentDefinition> fragments = new TreeMap<>();
        private final Map<String, ScalarType> codecs = new TreeMap<>();
        // the records that hold the fragments of a result, and the records of the fragments that they hold
        private final Map<String, ModelType> holders = new HashMap<>();
        private final Set<String> fragmentRecords = new HashSet<>();
        // the records that have a holder
        private final Set<String> readers = new HashSet<>();
        private final Set<String> abstractTypes = new HashSet<>();
        private final Set<String> legacyTolerantRecords = new HashSet<>();

        Emission(Ir ir, Options options, JavaLangCollisions collisions) {
            this.ir = ir;
            this.options = options;
            this.collisions = collisions;
            this.types = new JavaTypes(options.nullableAnnotation());
        }

        List<GeneratedFile> run() {
            for (AbstractType type : ir.abstractTypes()) {
                if (type.sealed()) {
                    for (Names member : type.members()) {
                        permitted.add(member.qualifiedName());
                        if (member.sdlName().equals(type.names().sdlName())) {
                            others.add(member.qualifiedName());
                        }
                    }
                }
            }
            for (FragmentDefinition fragment : ir.fragments()) {
                fragments.put(fragment.names().sdlName(), fragment);
            }
            Map<String, ModelType> models = new HashMap<>();
            ir.models().forEach(model -> models.put(model.names().qualifiedName(), model));
            boolean legacy = options.clientStyle() == ClientStyle.APOLLO_LEGACY;
            Set<Names> fragmentRoots = legacy ? new LinkedHashSet<>() : Set.of();
            for (ModelType model : ir.models()) {
                if (model.fragments() != null) {
                    readers.add(model.names().qualifiedName());
                    ModelType holder = models.get(model.fragments().qualifiedName());
                    holders.put(holder.names().qualifiedName(), holder);
                    for (Field field : holder.fields()) {
                        Names root = ((TypeRef.Reference) field.type()).target();
                        fragmentRecords.add(root.qualifiedName());
                        if (legacy) {
                            fragmentRoots.add(root);
                        }
                    }
                }
            }
            // a fragment on an abstract type is a sealed interface, and its members read the same object as the selection that spreads it
            for (AbstractType type : ir.abstractTypes()) {
                abstractTypes.add(type.names().qualifiedName());
                if (fragmentRecords.contains(type.names().qualifiedName())) {
                    type.members().forEach(member -> fragmentRecords.add(member.qualifiedName()));
                }
            }
            if (legacy && !fragmentRoots.isEmpty()) {
                Map<String, AbstractType> abstractTypesByName = new HashMap<>();
                ir.abstractTypes().forEach(type -> abstractTypesByName.put(type.names().qualifiedName(), type));
                Set<String> visited = new HashSet<>();
                for (Names root : fragmentRoots) {
                    markLegacyTolerantRecords(root, models, abstractTypesByName, visited);
                }
            }
            for (ScalarType scalar : ir.scalars()) {
                codecs.put(scalar.names().sdlName(), scalar);
                if (scalar.hasCodec()) {
                    add(new Names(scalar.names().sdlName(), scalar.names().packageName(), scalar.codecName()), ScalarCodecs.codec(scalar, options),
                            ScalarCodecs.needsExplicitJavaLangImports(scalar));
                }
            }
            ir.enums().forEach(this::enumeration);
            ir.inputs().forEach(this::input);
            ir.abstractTypes().forEach(this::abstractType);
            ir.models().forEach(this::model);
            ir.operations().forEach(this::operation);
            if (options.generateInterface()) {
                clientInterface();
            }
            if (options.generateClientClass()) {
                clientClass();
            }
            write();
            for (String packageName : packages) {
                files.add(new GeneratedFile(JavaEmitter.path(packageName, "package-info"), JavaEmitter.packageInfo(packageName, true, options)));
            }
            files.sort(Comparator.comparing(GeneratedFile::path));
            return files;
        }

        private void markLegacyTolerantRecords(Names names, Map<String, ModelType> models, Map<String, AbstractType> abstractTypes,
                                               Set<String> visited) {
            String name = names.qualifiedName();
            if (!visited.add(name)) {
                return;
            }
            ModelType model = models.get(name);
            if (model != null) {
                legacyTolerantRecords.add(name);
                for (Field field : model.fields()) {
                    if (field.arguments().isEmpty() && !holds(model, field)) {
                        markLegacyTolerantRecords(field.type(), models, abstractTypes, visited);
                    }
                }
                return;
            }
            AbstractType abstractType = abstractTypes.get(name);
            if (abstractType != null) {
                legacyTolerantRecords.add(name);
                for (Field field : abstractType.fields()) {
                    if (field.arguments().isEmpty()) {
                        markLegacyTolerantRecords(field.type(), models, abstractTypes, visited);
                    }
                }
                for (Names member : abstractType.members()) {
                    markLegacyTolerantRecords(member, models, abstractTypes, visited);
                }
            }
        }

        private void markLegacyTolerantRecords(TypeRef type, Map<String, ModelType> models, Map<String, AbstractType> abstractTypes,
                                               Set<String> visited) {
            if (type instanceof TypeRef.Reference reference) {
                markLegacyTolerantRecords(reference.target(), models, abstractTypes, visited);
            } else if (type instanceof TypeRef.ListOf list) {
                markLegacyTolerantRecords(list.element(), models, abstractTypes, visited);
            }
        }

        private boolean ignoresUnknownProperties(Names names) {
            Set<String> tolerant = options.clientStyle() == ClientStyle.APOLLO_LEGACY ? legacyTolerantRecords : fragmentRecords;
            return tolerant.contains(names.qualifiedName());
        }

        // a type is written after the nested types are attached: the name of a nested type is the names of its enclosing types and its own,
        // separated by dots
        private void add(Names names, TypeSpec.Builder spec) {
            add(names, spec, false);
        }

        private void add(Names names, TypeSpec.Builder spec, boolean explicitJavaLangImports) {
            specs.put(names.qualifiedName(), new Declared(names, spec, explicitJavaLangImports));
        }

        private void write() {
            List<Declared> nestedTypes = specs.values().stream().filter(Declared::nested)
                    .sorted(Comparator.comparingInt((Declared declared) -> declared.names().simpleName().split("\\.").length).reversed()).toList();
            for (Declared nested : nestedTypes) {
                String simple = nested.names().simpleName();
                Declared parent = specs.get(JavaTypes.qualify(nested.names().packageName(), simple.substring(0, simple.lastIndexOf('.'))));
                // a type that an interface declares is public and static
                if (interfaces.contains(parent.names().qualifiedName()) && !nested.spec().modifiers.contains(Modifier.STATIC)) {
                    nested.spec().addModifiers(Modifier.STATIC);
                }
                parent.spec().addType(nested.spec().build());
            }
            for (Declared declared : specs.values()) {
                if (!declared.nested()) {
                    Names names = declared.names();
                    files.add(new GeneratedFile(JavaEmitter.path(names.packageName(), names.simpleName()),
                            JavaEmitter.write(names.packageName(), declared.spec(), declared.explicitJavaLangImports(), collisions)));
                    packages.add(names.packageName());
                }
            }
        }

        // ----- enums, inputs

        // Micronaut Serialization reads a name that no constant has as an error and has no default constant of its own, so the enum
        // names its deserializer, which reads such a name as the constant for the values that the client does not know
        private void enumeration(EnumType type) {
            ClassName self = JavaTypes.className(type.names());
            TypeSpec.Builder spec = TypeSpec.enumBuilder(type.names().simpleName()).addModifiers(Modifier.PUBLIC);
            JavaEmitter.documentation(spec, type.docs());
            JavaEmitter.generated(spec, options);
            spec.addAnnotation(SERIALIZABLE);
            boolean legacy = options.clientStyle() == ClientStyle.APOLLO_LEGACY;
            Set<String> taken = new HashSet<>();
            boolean renamed = false;
            for (EnumValue value : type.values()) {
                taken.add(value.name());
                TypeSpec.Builder constant = legacy ? TypeSpec.anonymousClassBuilder("$S", value.sdlName()) : TypeSpec.anonymousClassBuilder("");
                JavaEmitter.documentation(constant, value.docs());
                if (!value.name().equals(value.sdlName())) {
                    renamed = true;
                    constant.addAnnotation(AnnotationSpec.builder(JSON_PROPERTY).addMember("value", "$S", value.sdlName()).build());
                }
                spec.addEnumConstant(value.name(), constant.build());
            }
            String unknown = legacy ? LEGACY_UNKNOWN : UNKNOWN;
            while (taken.contains(unknown)) {
                unknown += "_";
            }
            spec.addEnumConstant(unknown, (legacy ? TypeSpec.anonymousClassBuilder("$S", unknown) : TypeSpec.anonymousClassBuilder(""))
                    .addJavadoc("A value that this client does not know, such as one that the schema added after the code was generated.\n")
                    .addAnnotation(JSON_ENUM_DEFAULT).build());
            if (legacy) {
                // the field is private, and only its name gives way to a value of the same name
                String raw = "rawValue";
                while (taken.contains(raw)) {
                    raw += "_";
                }
                legacyMembers(spec, self, unknown, raw);
            }
            ClassName fallback = self.nestedClass(FALLBACK);
            spec.addAnnotation(AnnotationSpec.builder(DESERIALIZABLE).addMember("using", "$T.class", fallback).build());
            TypeName argument = ParameterizedTypeName.get(ARGUMENT, WildcardTypeName.supertypeOf(self));
            MethodSpec.Builder read = MethodSpec.methodBuilder("deserialize").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                    .returns(self).addException(java.io.IOException.class)
                    .addParameter(DECODER, "decoder").addParameter(DECODER_CONTEXT, "context").addParameter(argument, "type");
            if (legacy) {
                read.addStatement("return safeValueOf(decoder.decodeString())");
            } else if (renamed) {
                // a constant is not named like its value here, so each value is matched by the name of the schema
                read.addCode("return switch (decoder.decodeString()) {\n$>");
                type.values().forEach(value -> read.addCode("case $S -> $T.$L;\n", value.sdlName(), self, value.name()));
                read.addCode("default -> $L;\n$<};\n", unknown);
            } else {
                read.addStatement("$T name = decoder.decodeString()", String.class)
                        .beginControlFlow("for ($T constant : values())", self)
                        .beginControlFlow("if (constant.name().equals(name))")
                        .addStatement("return constant")
                        .endControlFlow()
                        .endControlFlow()
                        .addStatement("return $L", unknown);
            }
            spec.addType(TypeSpec.classBuilder(FALLBACK).addModifiers(Modifier.STATIC, Modifier.FINAL)
                    .addJavadoc("Reads a name that no constant has as {@link #$L}.\n", unknown)
                    .addAnnotation(SINGLETON)
                    .addSuperinterface(ParameterizedTypeName.get(DESERIALIZER, self))
                    .addMethod(read.build())
                    .build());
            add(type.names(), spec);
        }

        // the legacy shapes of an enum: the value as the schema spells it, and the constant that a value of another schema version reads as
        private void legacyMembers(TypeSpec.Builder spec, ClassName self, String unknown, String raw) {
            spec.addField(FieldSpec.builder(String.class, raw, Modifier.PRIVATE, Modifier.FINAL).build());
            spec.addMethod(MethodSpec.constructorBuilder().addParameter(String.class, "rawValue").addStatement("this.$N = rawValue", raw).build());
            spec.addMethod(MethodSpec.methodBuilder("rawValue").addModifiers(Modifier.PUBLIC).returns(String.class)
                    .addJavadoc("The value as the schema spells it.\n").addStatement("return $N", raw).build());
            spec.addMethod(MethodSpec.methodBuilder("safeValueOf").addModifiers(Modifier.PUBLIC, Modifier.STATIC).returns(self)
                    .addParameter(String.class, "rawValue")
                    .addJavadoc("The constant of a value as the schema spells it, or {@link #$L} for a value that this client does not know.\n", unknown)
                    .beginControlFlow("for ($T constant : values())", self)
                    .beginControlFlow("if (constant != $L && constant.$N.equals(rawValue))", unknown, raw)
                    .addStatement("return constant")
                    .endControlFlow()
                    .endControlFlow()
                    .addStatement("return $L", unknown)
                    .build());
        }

        private void input(InputType type) {
            TypeSpec.Builder spec = sentRecordSpec(type.names());
            List<Field> documented = new ArrayList<>();
            for (InputField field : type.fields()) {
                documented.add(new Field(field.sdlName(), ClientIdentifiers.of(field.name()), field.type(), false, List.of(), field.docs(), field.directives(),
                        field.origin()));
            }
            JavaEmitter.recordDocumentation(spec, type.docs(), documented);
            // a record component named builder has the accessor builder(), which the static factory cannot share, so that record gets no builder
            if (options.clientStyle() == ClientStyle.APOLLO_LEGACY
                    && type.fields().stream().noneMatch(field -> ClientIdentifiers.of(field.name()).equals("builder"))) {
                List<ClientBuilders.Slot> slots = new ArrayList<>();
                for (InputField field : type.fields()) {
                    slots.add(slot(ClientIdentifiers.of(field.name()), field.type(), field.presence()));
                }
                ClassName self = JavaTypes.className(type.names());
                ClientBuilders.add(spec, self, self.simpleName(), slots, self, null);
            }
            List<ParameterSpec> components = new ArrayList<>();
            Set<String> absentable = new HashSet<>();
            for (InputField field : type.fields()) {
                ParameterSpec.Builder component = ParameterSpec.builder(valueType(field.type(), field.presence()), ClientIdentifiers.of(field.name()));
                inputValueComponent(component, field.presence());
                wire(component, field.type());
                property(component, field.name());
                if (field.docs().deprecation() != null) {
                    component.addAnnotation(JavaEmitter.DEPRECATED);
                }
                ParameterSpec built = component.build();
                spec.addRecordComponent(built);
                components.add(built);
                if (field.presence() != Presence.REQUIRED) {
                    absentable.add(built.name);
                }
            }
            omittedWhenAbsent(spec, components, absentable);
            add(type.names(), spec);
        }

        // a name that the identifier rules change keeps its wire name through the serialization annotation
        private void property(ParameterSpec.Builder component, String wireName) {
            if (ClientIdentifiers.renamed(wireName)) {
                component.addAnnotation(AnnotationSpec.builder(JSON_PROPERTY).addMember("value", "$S", wireName).build());
            }
        }

        // a scalar with a wire form is read and written by its codec, at the position of a value, a list of values or an InputValue of them
        private void wire(ParameterSpec.Builder component, TypeRef type) {
            TypeRef leaf = type;
            while (leaf instanceof TypeRef.ListOf list) {
                leaf = list.element();
            }
            if (leaf instanceof TypeRef.Mapped mapped && mapped.scalar() != null) {
                ScalarType scalar = codecs.get(mapped.scalar());
                ClassName codec = ClassName.get(scalar.names().packageName(), scalar.codecName());
                component.addAnnotation(AnnotationSpec.builder(SERIALIZABLE).addMember("using", "$T.class", codec).build());
                component.addAnnotation(AnnotationSpec.builder(DESERIALIZABLE).addMember("using", "$T.class", codec).build());
            }
        }

        // a position that the caller may leave out is an InputValue, which tells a left-out value from an explicit null and from a value,
        // whatever its GraphQL type says; a required position has its own type, so it cannot be left out
        private TypeName valueType(TypeRef type, Presence presence) {
            return presence == Presence.REQUIRED ? types.component(type, false)
                    : ParameterizedTypeName.get(INPUT_VALUE, types.wrapped(type));
        }

        // Micronaut Serialization 3 generates deserializers that pass null for a record component whose property is not in the JSON, and never
        // asks the deserializer of the component for a default, so the canonical constructor turns that null into the omitted value
        private void omittedWhenAbsent(TypeSpec.Builder spec, List<ParameterSpec> components, Set<String> absentable) {
            if (absentable.isEmpty()) {
                return;
            }
            MethodSpec.Builder constructor = MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC);
            for (ParameterSpec component : components) {
                constructor.addParameter(component);
                if (absentable.contains(component.name)) {
                    constructor.addStatement("this.$N = $N == null ? $T.omitted() : $N", component.name, component.name, INPUT_VALUE,
                            component.name);
                } else {
                    constructor.addStatement("this.$N = $N", component.name, component.name);
                }
            }
            spec.addMethod(constructor.build());
        }

        private void inputValueComponent(ParameterSpec.Builder component, Presence presence) {
            if (presence != Presence.REQUIRED) {
                component.addAnnotation(NON_NULL);
            }
        }

        // a builder setter takes the type of a required position, and the nullable value type that the InputValue wraps otherwise
        private ClientBuilders.Slot slot(String name, TypeRef type, Presence presence) {
            boolean required = presence == Presence.REQUIRED;
            return new ClientBuilders.Slot(name, required ? types.component(type, false) : types.nullableValue(type), types.wrapped(type), required);
        }

        private TypeSpec.Builder recordSpec(Names names) {
            TypeSpec.Builder spec = TypeSpec.recordBuilder(JavaTypes.className(names).simpleName()).addModifiers(Modifier.PUBLIC);
            JavaEmitter.generated(spec, options);
            spec.addAnnotation(SERDEABLE);
            return spec;
        }

        // a record that is sent leaves out an InputValue that is omitted and nothing else: the default inclusion of Micronaut Serialization
        // would also leave out an empty list that a required position holds, and the inclusion ALWAYS would write the omitted value as null
        private TypeSpec.Builder sentRecordSpec(Names names) {
            return recordSpec(names).addAnnotation(AnnotationSpec.builder(JSON_INCLUDE)
                    .addMember("value", "$T.$L", JSON_INCLUDE_VALUE, "NON_ABSENT").build());
        }

        // ----- result models

        private void model(ModelType type) {
            Names names = type.names();
            boolean reads = type.fragments() != null;
            TypeSpec.Builder spec = reads ? readingRecordSpec(names) : holders.containsKey(names.qualifiedName()) ? bareRecordSpec(names)
                    : recordSpec(names);
            if (ignoresUnknownProperties(names)) {
                spec.addAnnotation(AnnotationSpec.builder(JSON_IGNORE_PROPERTIES).addMember("ignoreUnknown", "$L", true).build());
            }
            List<Field> components = type.fields().stream().filter(field -> field.arguments().isEmpty()).toList();
            JavaEmitter.recordDocumentation(spec, type.docs(), components.stream().map(field -> new Field(field.sdlName(),
                    ClientIdentifiers.of(field.name()), field.type(), false, List.of(), field.docs(), field.directives(), field.origin())).toList());
            if (others.contains(names.qualifiedName())) {
                spec.addJavadoc("$L\n", "The object types that the selection does not name; the field {@code __typename} holds the name of the type.");
            }
            for (Names implemented : type.implemented()) {
                spec.addSuperinterface(JavaTypes.className(implemented));
            }
            for (Names member : type.memberOf()) {
                spec.addSuperinterface(JavaTypes.className(member));
            }
            // the record that reads the types that the selection does not name, and a type that the client does not know, is the marker
            if (others.contains(names.qualifiedName())) {
                spec.addSuperinterface(OTHER_TYPE);
            }
            for (Field field : components) {
                ParameterSpec.Builder component = component(field);
                if (reads && holds(type, field)) {
                    component.addAnnotation(JSON_IGNORE);
                }
                spec.addRecordComponent(component.build());
            }
            if (reads) {
                spec.addType(wire(type, components));
                spec.addType(reader(type, components));
            }
            add(names, spec);
        }

        private ParameterSpec.Builder component(Field field) {
            ParameterSpec.Builder component = ParameterSpec.builder(types.component(field), ClientIdentifiers.of(field.name()));
            wire(component, field.type());
            property(component, field.name());
            if (field.docs().deprecation() != null) {
                component.addAnnotation(JavaEmitter.DEPRECATED);
            }
            return component;
        }

        private static boolean holds(ModelType type, Field field) {
            return field.type() instanceof TypeRef.Reference reference && reference.target().equals(type.fragments());
        }

        // a record that has fragments is written as its components that the reply holds, and read by its own deserializer, which reads the
        // object once for the record and once for each fragment: the same names are properties of the record and of its fragments, which an
        // unwrapped component cannot read
        private TypeSpec.Builder readingRecordSpec(Names names) {
            ClassName self = JavaTypes.className(names);
            TypeSpec.Builder spec = TypeSpec.recordBuilder(self.simpleName()).addModifiers(Modifier.PUBLIC);
            JavaEmitter.generated(spec, options);
            spec.addAnnotation(SERIALIZABLE);
            spec.addAnnotation(AnnotationSpec.builder(DESERIALIZABLE).addMember("using", "$T.class", self.nestedClass(READER)).build());
            return spec;
        }

        // the holder of the fragments is only a component that the deserializer of its record fills
        private TypeSpec.Builder bareRecordSpec(Names names) {
            TypeSpec.Builder spec = TypeSpec.recordBuilder(JavaTypes.className(names).simpleName()).addModifiers(Modifier.PUBLIC);
            JavaEmitter.generated(spec, options);
            return spec;
        }

        // the components that the reply holds, read as they are
        private TypeSpec wire(ModelType type, List<Field> components) {
            TypeSpec.Builder spec = TypeSpec.recordBuilder(WIRE);
            JavaEmitter.generated(spec, options);
            spec.addAnnotation(DESERIALIZABLE);
            if (ignoresUnknownProperties(type.names())) {
                spec.addAnnotation(AnnotationSpec.builder(JSON_IGNORE_PROPERTIES).addMember("ignoreUnknown", "$L", true).build());
            }
            for (Field field : components) {
                if (!holds(type, field)) {
                    spec.addRecordComponent(component(field).build());
                }
            }
            return spec.build();
        }

        private TypeSpec reader(ModelType type, List<Field> components) {
            ClassName self = JavaTypes.className(type.names());
            ClassName wire = self.nestedClass(WIRE);
            ClassName holder = JavaTypes.className(type.fragments());
            ModelType held = holders.get(type.fragments().qualifiedName());
            // a fragment is read once for an object only when a read of the object can reach it twice: a fragment class that is itself spread, or
            // a record that spreads a fragment that has a reader of its own (or an abstract one); the other records read as plain deserializers
            boolean scoped = fragmentRecords.contains(type.names().qualifiedName()) || held.fields().stream().anyMatch(fragment -> {
                String target = ((TypeRef.Reference) fragment.type()).target().qualifiedName();
                return readers.contains(target) || abstractTypes.contains(target);
            });
            MethodSpec.Builder read = MethodSpec.methodBuilder("deserialize").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                    .returns(self).addException(java.io.IOException.class)
                    .addParameter(DECODER, "decoder").addParameter(DECODER_CONTEXT, "context")
                    .addParameter(ParameterizedTypeName.get(ARGUMENT, WildcardTypeName.supertypeOf(self)), "type")
                    .addStatement("$T node = decoder.decodeNode()", JSON_NODE);
            MethodSpec.Builder body = read;
            if (scoped) {
                read.addStatement("return $T.once(node, scope -> read(node, scope))", FRAGMENT_READS);
                body = MethodSpec.methodBuilder("read").addModifiers(Modifier.PRIVATE).returns(self)
                        .addException(java.io.IOException.class).addParameter(JSON_NODE, "node")
                        .addParameter(FRAGMENT_SCOPE, "scope");
            }
            body.addStatement("$T wire = mapper.readValueFromTree(node, $T.of($T.class))", wire, ARGUMENT, wire);
            List<CodeBlock> fragmentValues = new ArrayList<>();
            for (Field fragment : held.fields()) {
                ClassName record = JavaTypes.className(((TypeRef.Reference) fragment.type()).target());
                String variable = "fragment" + fragmentValues.size();
                if (scoped) {
                    String target = ((TypeRef.Reference) fragment.type()).target().qualifiedName();
                    body.addStatement("$T $L = scope.$L($T.class, () -> mapper.readValueFromTree(node, $T.of($T.class)))", record, variable,
                            readers.contains(target) || abstractTypes.contains(target) ? "spread" : "value", record, ARGUMENT, record);
                } else {
                    body.addStatement("$T $L = mapper.readValueFromTree(node, $T.of($T.class))", record, variable, ARGUMENT, record);
                }
                fragmentValues.add(CodeBlock.of("$L", variable));
            }
            List<CodeBlock> values = new ArrayList<>();
            for (Field field : components) {
                values.add(holds(type, field) ? CodeBlock.of("new $T($L)", holder, CodeBlock.join(fragmentValues, ", "))
                        : CodeBlock.of("wire.$L()", ClientIdentifiers.of(field.name())));
            }
            body.addStatement("return new $T($L)", self, CodeBlock.join(values, ", "));
            TypeSpec.Builder reader = TypeSpec.classBuilder(READER).addModifiers(Modifier.STATIC, Modifier.FINAL)
                    .addAnnotation(SINGLETON)
                    .addSuperinterface(ParameterizedTypeName.get(DESERIALIZER, self))
                    .addField(FieldSpec.builder(JSON_MAPPER, "mapper", Modifier.PRIVATE, Modifier.FINAL).build())
                    .addMethod(MethodSpec.constructorBuilder().addParameter(JSON_MAPPER, "mapper").addStatement("this.mapper = mapper").build())
                    .addMethod(read.build());
            if (scoped) {
                reader.addMethod(body.build());
            }
            return reader.build();
        }

        private void abstractType(AbstractType type) {
            Names names = type.names();
            TypeSpec.Builder spec = TypeSpec.interfaceBuilder(JavaTypes.className(names).simpleName()).addModifiers(Modifier.PUBLIC);
            if (type.sealed()) {
                spec.addModifiers(Modifier.SEALED);
                // a member that several object types are read as is listed once
                Map<String, Names> distinct = new LinkedHashMap<>();
                type.members().forEach(member -> distinct.putIfAbsent(member.qualifiedName(), member));
                distinct.values().forEach(member -> spec.addPermittedSubclass(JavaTypes.className(member)));
            } else if (permitted.contains(names.qualifiedName())) {
                spec.addModifiers(Modifier.NON_SEALED);
            }
            JavaEmitter.documentation(spec, type.docs());
            JavaEmitter.generated(spec, options);
            if (!type.members().isEmpty()) {
                polymorphic(spec, type, type.sealed() && (type.members().stream().anyMatch(member -> readers.contains(member.qualifiedName()))
                        || type.members().stream().map(Names::qualifiedName).distinct().count() < type.members().size()));
            }
            for (Names implemented : type.implemented()) {
                spec.addSuperinterface(JavaTypes.className(implemented));
            }
            for (Field field : type.fields()) {
                if (field.arguments().isEmpty()) {
                    spec.addMethod(MethodSpec.methodBuilder(ClientIdentifiers.of(field.name())).addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                            .returns(types.component(field)).build());
                }
            }
            interfaces.add(names.qualifiedName());
            add(names, spec);
        }

        // the member is chosen by the field __typename, which the document always selects on an abstract type; a type that the
        // selection does not name is read as the member that has the name of the abstract type
        private void polymorphic(TypeSpec.Builder spec, AbstractType type, boolean reads) {
            if (reads) {
                // a record that has fragments is read by a deserializer of its own, and a lookup of the deserializer of the interface then
                // finds the deserializers of the records instead of reading the members by name: the interface has its own as well
                ClassName self = JavaTypes.className(type.names());
                spec.addAnnotation(SERIALIZABLE);
                spec.addAnnotation(AnnotationSpec.builder(DESERIALIZABLE).addMember("using", "$T.class", self.nestedClass(abstractReaderName(self))).build());
                spec.addType(abstractReader(type, self));
            } else {
                spec.addAnnotation(SERDEABLE);
            }
            AnnotationSpec.Builder info = AnnotationSpec.builder(JSON_TYPE_INFO)
                    .addMember("use", "$T.$L", JSON_TYPE_INFO_ID, "NAME")
                    .addMember("property", "$S", TYPENAME)
                    .addMember("visible", "$L", true);
            Names other = type.members().stream().filter(member -> member.sdlName().equals(type.names().sdlName())).findFirst().orElse(null);
            if (other != null) {
                info.addMember("defaultImpl", "$T.class", JavaTypes.className(other));
            }
            spec.addAnnotation(info.build());
            AnnotationSpec.Builder subtypes = AnnotationSpec.builder(JSON_SUB_TYPES);
            boolean any = false;
            for (Names member : type.members()) {
                if (!member.equals(other)) {
                    subtypes.addMember("value", "$L", AnnotationSpec.builder(JSON_SUB_TYPE)
                            .addMember("value", "$T.class", JavaTypes.className(member))
                            .addMember("name", "$S", member.sdlName()).build());
                    any = true;
                }
            }
            if (any) {
                spec.addAnnotation(subtypes.build());
            }
        }

        // a sealed interface that is itself named Reader cannot nest a class of that name
        private static String abstractReaderName(ClassName self) {
            return self.simpleName().equals(READER) ? READER + "1" : READER;
        }

        // the deserializer of a sealed interface whose members include a record that has fragments: it reads the object once and hands it to the
        // record of the member that __typename names
        private TypeSpec abstractReader(AbstractType type, ClassName self) {
            Names other = type.members().stream().filter(member -> member.sdlName().equals(type.names().sdlName())).findFirst().orElseThrow();
            MethodSpec.Builder read = MethodSpec.methodBuilder("deserialize").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                    .returns(self).addException(java.io.IOException.class)
                    .addParameter(DECODER, "decoder").addParameter(DECODER_CONTEXT, "context")
                    .addParameter(ParameterizedTypeName.get(ARGUMENT, WildcardTypeName.supertypeOf(self)), "type")
                    .addStatement("$T node = decoder.decodeNode()", JSON_NODE)
                    .addStatement("$T typename = node.get($S)", JSON_NODE, TYPENAME)
                    .addStatement("$T name = typename != null && typename.isString() ? typename.getStringValue() : $S", String.class, "");
            for (Names member : type.members()) {
                if (!member.equals(other)) {
                    read.beginControlFlow("if (name.equals($S))", member.sdlName())
                            .addStatement("return mapper.readValueFromTree(node, $T.of($T.class))", ARGUMENT, JavaTypes.className(member))
                            .endControlFlow();
                }
            }
            read.addStatement("return mapper.readValueFromTree(node, $T.of($T.class))", ARGUMENT, JavaTypes.className(other));
            return TypeSpec.classBuilder(abstractReaderName(self)).addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
                    .addAnnotation(SINGLETON)
                    .addSuperinterface(ParameterizedTypeName.get(DESERIALIZER, self))
                    .addField(FieldSpec.builder(JSON_MAPPER, "mapper", Modifier.PRIVATE, Modifier.FINAL).build())
                    .addMethod(MethodSpec.constructorBuilder().addParameter(JSON_MAPPER, "mapper").addStatement("this.mapper = mapper").build())
                    .addMethod(read.build())
                    .build();
        }

        // ----- operations

        private void operation(OperationDocument operation) {
            Names variablesNames = operation.variablesType();
            TypeSpec.Builder variables = operation.variables().isEmpty() ? recordSpec(variablesNames) : sentRecordSpec(variablesNames);
            variables.addJavadoc("The variables of the operation {@code $L}.\n", operation.names().sdlName());
            List<ParameterSpec> components = new ArrayList<>();
            Set<String> absentable = new HashSet<>();
            for (Variable variable : operation.variables()) {
                ParameterSpec.Builder component = ParameterSpec.builder(valueType(variable.type(), variable.presence()), ClientIdentifiers.of(variable.name()));
                inputValueComponent(component, variable.presence());
                wire(component, variable.type());
                property(component, variable.name());
                ParameterSpec built = component.build();
                variables.addRecordComponent(built);
                components.add(built);
                if (variable.presence() != Presence.REQUIRED) {
                    absentable.add(built.name);
                }
            }
            omittedWhenAbsent(variables, components, absentable);
            add(variablesNames, variables);
            TypeSpec.Builder request = request(operation, JavaTypes.className(variablesNames));
            if (options.clientStyle() == ClientStyle.APOLLO_LEGACY) {
                List<ClientBuilders.Slot> slots = new ArrayList<>();
                for (Variable variable : operation.variables()) {
                    slots.add(slot(ClientIdentifiers.of(variable.name()), variable.type(), variable.presence()));
                }
                ClassName self = JavaTypes.className(operation.names());
                ClientBuilders.add(request, self, self.simpleName(), slots, self, JavaTypes.className(variablesNames));
            }
            add(operation.names(), request);
        }

        // one method for each query and mutation (the declarative client cannot run a subscription), named like the operation with a lower-case first letter, whose parameters are the variables as the
        // variables record has them and whose result is the payload of the request class
        private void clientInterface() {
            Names names = new Names(options.clientInterface(), options.packageName(), options.clientInterface());
            TypeSpec.Builder spec = TypeSpec.interfaceBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC);
            spec.addJavadoc("The declarative client of the operations: one method for each operation, which the annotation processor of the client checks against the schema.\n");
            JavaEmitter.generated(spec, options);
            AnnotationSpec.Builder client = AnnotationSpec.builder(GRAPHQL_CLIENT);
            if (!options.clientId().isEmpty()) {
                client.addMember("id", "$S", options.clientId());
            }
            if (!options.clientSchema().isEmpty()) {
                client.addMember("schema", "$S", options.clientSchema());
            }
            spec.addAnnotation(client.build());
            for (OperationDocument operation : ir.operations()) {
                if (operation.kind() == Operation.SUBSCRIPTION) {
                    continue;
                }
                ClassName request = JavaTypes.className(operation.names());
                TypeName result = types.component(operation.result(), false);
                String method = ClientIdentifiers.of(operation.names().sdlName());
                MethodSpec.Builder builder = MethodSpec.methodBuilder(method).addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                        .addJavadoc("Runs the $L {@code $L}.\n", operation.kind().name().toLowerCase(java.util.Locale.ROOT), operation.names().sdlName())
                        .addAnnotation(operationAnnotation(request))
                        .returns(result);
                for (Variable variable : operation.variables()) {
                    ParameterSpec.Builder parameter = ParameterSpec.builder(valueType(variable.type(), variable.presence()),
                            ClientIdentifiers.of(variable.name()));
                    if (ClientIdentifiers.renamed(variable.name())) {
                        parameter.addAnnotation(AnnotationSpec.builder(GRAPHQL_VARIABLE).addMember("value", "$S", variable.name()).build());
                    }
                    builder.addParameter(parameter.build());
                }
                spec.addMethod(builder.build());
            }
            add(names, spec);
        }

        // the methods of the interface as a plain class over a GraphQLHttpClient that the caller passes in, which is how a client that is chosen at
        // run time runs them: each method builds the request class of its operation and sends it with the client, so it behaves as a call of the
        // request class on that client. A call returns the payload and fails with the exception of the errors of the response, as the method of
        // the interface does; the future method completes with the payload or with that exception, and cancelling it cancels the call, as the
        // future method of the interface does. The class is no bean, takes no annotation and implements nothing, so the processor of the client
        // has nothing to introduce or to check in it.
        private void clientClass() {
            Names names = new Names(options.effectiveClientClass(), options.packageName(), options.effectiveClientClass());
            TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
            boolean async = false;
            spec.addJavadoc("The operations of the client as a class: one method for each operation, and a method with the suffix {@code $L} that returns a\n"
                    + "{@code CompletableFuture}, which send the request classes with the {@code GraphQLHttpClient} that the constructor takes.\n",
                    Options.CLIENT_CLASS_ASYNC_SUFFIX);
            JavaEmitter.generated(spec, options);
            spec.addField(FieldSpec.builder(GRAPHQL_HTTP_CLIENT, "client", Modifier.PRIVATE, Modifier.FINAL).build());
            spec.addMethod(MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC)
                    .addJavadoc("Creates the operations over a client.\n\n@param client the client that sends every operation; it is not closed by this class\n")
                    .addParameter(GRAPHQL_HTTP_CLIENT, "client")
                    .addStatement("this.client = $T.requireNonNull(client, $S)", OBJECTS, "client").build());
            for (OperationDocument operation : ir.operations()) {
                if (operation.kind() == Operation.SUBSCRIPTION) {
                    continue;
                }
                ClassName request = JavaTypes.className(operation.names());
                ClassName variables = JavaTypes.className(operation.variablesType());
                String method = ClientIdentifiers.of(operation.names().sdlName());
                String kind = operation.kind().name().toLowerCase(java.util.Locale.ROOT);
                List<ParameterSpec> parameters = new ArrayList<>();
                for (Variable variable : operation.variables()) {
                    parameters.add(ParameterSpec.builder(valueType(variable.type(), variable.presence()), ClientIdentifiers.of(variable.name())).build());
                }
                CodeBlock send = CodeBlock.of("new $T(new $T($L))", request, variables,
                        String.join(", ", parameters.stream().map(parameter -> parameter.name).toList()));
                spec.addMethod(MethodSpec.methodBuilder(method).addModifiers(Modifier.PUBLIC)
                        .addJavadoc("Runs the $L {@code $L} and returns its payload.\n", kind, operation.names().sdlName())
                        .returns(types.component(operation.result(), false)).addParameters(parameters)
                        .addStatement("return this.client.executeBlocking($L).dataOrThrow()", send).build());
                spec.addMethod(MethodSpec.methodBuilder(method + Options.CLIENT_CLASS_ASYNC_SUFFIX).addModifiers(Modifier.PUBLIC)
                        .addJavadoc("Runs the $L {@code $L} without blocking: the future completes with its payload.\n", kind, operation.names().sdlName())
                        .returns(ParameterizedTypeName.get(COMPLETABLE_FUTURE, types.reference(operation.result()))).addParameters(parameters)
                        .addStatement("return $L(this.client.executeAsync($L))", CLIENT_CLASS_DATA, send).build());
                async = true;
            }
            if (async) {
                spec.addMethod(clientClassData());
            }
            add(names, spec);
        }

        // The future of the data of a response, for the future methods of the class. A plain thenApply would not do: it wraps a failure in a
        // CompletionException, which the future method of the interface does not, and cancelling or timing out the result would leave the
        // source call running. So the result is a future of its own: it completes with the data, or with the exception that dataOrThrow
        // throws, a failure of the source reaches it without the wrapper, and the end of the result before the source cancels the source.
        private MethodSpec clientClassData() {
            TypeVariableName data = TypeVariableName.get("T");
            ParameterizedTypeName response = ParameterizedTypeName.get(GRAPHQL_RESPONSE, data);
            ParameterizedTypeName source = ParameterizedTypeName.get(COMPLETABLE_FUTURE, response);
            ParameterizedTypeName result = ParameterizedTypeName.get(COMPLETABLE_FUTURE, data);
            return MethodSpec.methodBuilder(CLIENT_CLASS_DATA).addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                    .addJavadoc("The future of the data of the response that {@code source} completes with: the data, or the exception of {@code dataOrThrow};\n"
                            + "a failure of the source as it is, without {@code CompletionException}. Whatever completes the result first, a cancel or a timeout\n"
                            + "included, cancels the source, which stops the call.\n")
                    .addTypeVariable(data).returns(result).addParameter(source, "source")
                    .addStatement("$T result = new $T<>()", result, COMPLETABLE_FUTURE)
                    .addCode(CodeBlock.builder()
                            .add("source.whenComplete((response, failure) -> {\n").indent()
                            .beginControlFlow("if (failure != null)")
                            .addStatement("result.completeExceptionally(failure instanceof $T && failure.getCause() != null ? failure.getCause() : failure)",
                                    COMPLETION_EXCEPTION)
                            .addStatement("return")
                            .endControlFlow()
                            .beginControlFlow("try")
                            .addStatement("result.complete(response.dataOrThrow())")
                            .nextControlFlow("catch (RuntimeException e)")
                            .addStatement("result.completeExceptionally(e)")
                            .endControlFlow()
                            .unindent().add("});\n").build())
                    .addStatement("result.whenComplete((value, failure) -> source.cancel(true))")
                    .addStatement("return result").build();
        }

        // a style that reads the whole data object says so, because the compile-time check reads the value of the only root field otherwise
        private AnnotationSpec operationAnnotation(ClassName request) {
            AnnotationSpec.Builder annotation = AnnotationSpec.builder(GRAPHQL_OPERATION).addMember("value", "$T.DOCUMENT", request);
            if (options.clientStyle() != ClientStyle.DEFAULT) {
                annotation.addMember("payload", "$T.$L", GRAPHQL_OPERATION.nestedClass("Payload"), "DATA");
            }
            return annotation.build();
        }

        private TypeSpec.Builder request(OperationDocument operation, ClassName variablesType) {
            Names names = operation.names();
            ClassName self = JavaTypes.className(names);
            TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
            spec.addJavadoc("The request of the $L {@code $L}: its document, its variables and the types of its result. It sends nothing.\n",
                    operation.kind().name().toLowerCase(java.util.Locale.ROOT), names.sdlName());
            JavaEmitter.generated(spec, options);
            spec.addField(constant(String.class, "NAME", "$S", operation.names().sdlName(), "The name of the operation."));
            spec.addField(documentConstant(operation.documentText()));
            spec.addField(constant(String.class, "HASH", "$S", operation.documentHash(), "The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits."));
            spec.addField(constant(OPERATION_TYPE, "TYPE", "$T.$L", OPERATION_TYPE, operation.kind().name(), "The kind of the operation."));
            TypeRef payload = operation.result();
            String field = operation.payload() == Payload.FIELD ? rootField(operation) : null;
            if (field != null) {
                spec.addField(constant(String.class, "FIELD", "$S", field, "The response key of the one root field that the operation selects."));
            }
            TypeName payloadType = types.reference(payload);
            spec.addSuperinterface(ParameterizedTypeName.get(OPERATION_DESCRIPTOR, variablesType, payloadType));
            spec.addField(FieldSpec.builder(ParameterizedTypeName.get(ARGUMENT, payloadType), "RESULT", Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
                    .addJavadoc("The type of the payload: the value of the root field when the operation selects one, and the {@code data} object otherwise.\n")
                    .initializer(resultArgument(payload)).build());
            if (field == null) {
                spec.addField(FieldSpec.builder(ParameterizedTypeName.get(ARGUMENT, payloadType), "DATA", Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
                        .addJavadoc("The type that the {@code data} object of the response is read as.\n")
                        .initializer("RESULT").build());
            } else {
                TypeName map = ParameterizedTypeName.get(ClassName.get(Map.class), ClassName.get(String.class), payloadType);
                spec.addField(FieldSpec.builder(ParameterizedTypeName.get(ARGUMENT, map), "DATA", Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
                        .addJavadoc("The type that the {@code data} object of the response is read as: a map from the response key of the root field to its value.\n")
                        .initializer("$T.mapOf($T.STRING, RESULT)", ARGUMENT, ARGUMENT).build());
            }
            spec.addField(FieldSpec.builder(variablesType, "variables", Modifier.PRIVATE, Modifier.FINAL).build());
            spec.addMethod(MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC)
                    .addParameter(variablesType, "variables")
                    .addStatement("this.variables = $T.requireNonNull(variables, $S)", OBJECTS, "variables").build());
            if (operation.variables().isEmpty()) {
                spec.addMethod(MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC).addStatement("this(new $T())", variablesType).build());
            }
            spec.addMethod(accessor("getVariables", variablesType, "variables", "The variables of this request."));
            spec.addMethod(accessor("getName", ClassName.get(String.class), "NAME", "The name of the operation."));
            spec.addMethod(accessor("getDocument", ClassName.get(String.class), "DOCUMENT", "The document of the operation."));
            spec.addMethod(accessor("getHash", ClassName.get(String.class), "HASH", "The hash of the document."));
            spec.addMethod(accessor("getKind", OPERATION_TYPE, "TYPE", "The kind of the operation."));
            spec.addMethod(accessor("getResultType", ParameterizedTypeName.get(ARGUMENT, payloadType), "RESULT", "The type of the result."));
            spec.addMethod(rootField(field != null));
            spec.addMethod(MethodSpec.methodBuilder("equals").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC).returns(TypeName.BOOLEAN)
                    .addParameter(Object.class, "other")
                    .addStatement("return this == other || other instanceof $T that && variables.equals(that.variables)", self).build());
            spec.addMethod(MethodSpec.methodBuilder("hashCode").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC).returns(TypeName.INT)
                    .addStatement("return variables.hashCode()").build());
            spec.addMethod(MethodSpec.methodBuilder("toString").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                    .returns(ClassName.get(String.class)).addStatement("return NAME + variables").build());
            return spec;
        }

        // JavaPoet breaks a $S literal at a line or paragraph separator, which leaves it open, so a document with one is spelled here;
        // the string and therefore its hash are the same
        private static FieldSpec documentConstant(String document) {
            boolean separator = document.indexOf(0x2028) >= 0 || document.indexOf(0x2029) >= 0;
            return constant(String.class, "DOCUMENT", separator ? "$L" : "$S",
                    separator ? '"' + AnnotationTemplate.escape(document) + '"' : document,
                    "The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.");
        }

        private static FieldSpec constant(java.lang.reflect.Type type, String name, String format, Object value, String doc) {
            return FieldSpec.builder(type, name, Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL).addJavadoc(doc + "\n")
                    .initializer(format, value).build();
        }

        private static FieldSpec constant(ClassName type, String name, String format, Object first, Object second, String doc) {
            return FieldSpec.builder(type, name, Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL).addJavadoc(doc + "\n")
                    .initializer(format, first, second).build();
        }

        private static MethodSpec accessor(String name, TypeName type, String field, String doc) {
            return MethodSpec.methodBuilder(name).addAnnotation(Override.class).addModifiers(Modifier.PUBLIC).returns(type).addJavadoc("$L\n", doc)
                    .addStatement("return $L", field).build();
        }

        private MethodSpec rootField(boolean present) {
            String nullable = options.nullableAnnotation();
            TypeName string = ClassName.get(String.class);
            MethodSpec.Builder method = MethodSpec.methodBuilder("getRootField").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                    .addJavadoc("The response key of the one root field that the operation selects, or null when it selects more than one.\n");
            if (!nullable.isEmpty()) {
                string = string.annotated(AnnotationSpec.builder(JavaTypes.className(nullable)).build());
            }
            return method.returns(string).addStatement(present ? "return FIELD" : "return null").build();
        }

        // a payload that is a scalar with a wire form, or a list of them, has no record component to name the codec, so its argument does
        private CodeBlock resultArgument(TypeRef payload) {
            TypeRef leaf = payload;
            while (leaf instanceof TypeRef.ListOf list) {
                leaf = list.element();
            }
            if (leaf instanceof TypeRef.Mapped mapped && mapped.scalar() != null) {
                ScalarType scalar = codecs.get(mapped.scalar());
                ClassName codec = ClassName.get(scalar.names().packageName(), scalar.codecName());
                return CodeBlock.of("$T.using($L, $T.class)", SCALAR_CODEC, argument(payload), codec);
            }
            return argument(payload);
        }

        // the Micronaut argument of a type: of a class, or a list of an argument
        private CodeBlock argument(TypeRef type) {
            if (type instanceof TypeRef.ListOf list) {
                return list.element() instanceof TypeRef.ListOf ? CodeBlock.of("$T.listOf($L)", ARGUMENT, argument(list.element()))
                        : CodeBlock.of("$T.listOf($T.class)", ARGUMENT, types.plain(list.element()));
            }
            return CodeBlock.of("$T.of($T.class)", ARGUMENT, types.plain(type));
        }

        // the response key of the one root field, found through the fragments and inline fragments of the selection
        private String rootField(OperationDocument operation) {
            Set<String> keys = new LinkedHashSet<>();
            collect(operation.selection(), keys, new HashSet<>());
            return keys.size() == 1 ? keys.iterator().next() : null;
        }

        private void collect(SelectionSet selection, Set<String> keys, Set<String> visited) {
            for (SelectedField field : selection.fields()) {
                keys.add(field.responseKey());
            }
            for (InlineFragment inline : selection.inlineFragments()) {
                collect(inline.selection(), keys, visited);
            }
            selection.fragmentSpreads().forEach(spread -> {
                FragmentDefinition fragment = fragments.get(spread.name());
                if (fragment != null && visited.add(spread.name())) {
                    collect(fragment.selection(), keys, visited);
                }
            });
        }
    }
}

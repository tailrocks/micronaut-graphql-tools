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

import com.squareup.kotlinpoet.AnnotationSpec;
import com.squareup.kotlinpoet.ClassName;
import com.squareup.kotlinpoet.CodeBlock;
import com.squareup.kotlinpoet.FileSpec;
import com.squareup.kotlinpoet.FunSpec;
import com.squareup.kotlinpoet.KModifier;
import com.squareup.kotlinpoet.ParameterSpec;
import com.squareup.kotlinpoet.ParameterizedTypeName;
import com.squareup.kotlinpoet.PropertySpec;
import com.squareup.kotlinpoet.TypeName;
import com.squareup.kotlinpoet.TypeSpec;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Argument;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod;
import io.micronaut.graphql.tools.codegen.ir.DataLoaderParameter;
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
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.Docs;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.Operation;
import io.micronaut.graphql.tools.codegen.ir.shared.ResultShape;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.ir.shared.Wrapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The Kotlin emitter: writes the enums, the unions and interfaces (as {@code sealed interface} where the IR seals them), the object
 * models and the input types (as data classes, or mutable bean classes for {@code modelStyle} {@code BEAN}), the resolver contracts
 * and the name constants (an {@code object} of {@code const val}) of a server mode IR, with KotlinPoet. Output is Kotlin source,
 * UTF-8, {@code \n} line endings and one newline at the end. Client mode has no Kotlin output.
 */
final class KotlinEmitter implements Emitter {

    private static final String DEPRECATED_DIRECTIVE = "deprecated";
    private static final String GENERATOR = "io.micronaut.graphql.tools.codegen";
    private static final ClassName DEPRECATED = new ClassName("kotlin", "Deprecated");
    private static final ClassName THROWS = new ClassName("kotlin.jvm", "Throws");
    private static final ClassName EXCEPTION = new ClassName("kotlin", "Exception");
    private static final ClassName SUPPRESS_WILDCARDS = new ClassName("kotlin.jvm", "JvmSuppressWildcards");
    private static final ClassName INTROSPECTED = new ClassName("io.micronaut.core.annotation", "Introspected");
    private static final ClassName ARGUMENT_VALUE = new ClassName("io.micronaut.graphql.tools.input", "ArgumentValue");
    private static final ClassName SCHEMA_COORDINATE = new ClassName("io.micronaut.graphql.tools.annotation", "GraphQLSchemaCoordinate");
    private static final ClassName GRAPHQL_FIELD = new ClassName("io.micronaut.graphql.tools.annotation", "GraphQLField");
    private static final ClassName GRAPHQL_ARGUMENT = new ClassName("io.micronaut.graphql.tools.annotation", "GraphQLArgument");
    private static final ClassName GRAPHQL_TYPE = new ClassName("io.micronaut.graphql.tools.annotation", "GraphQLType");
    private static final ClassName ENVIRONMENT = new ClassName("graphql.schema", "DataFetchingEnvironment");
    private static final ClassName DATA_LOADER = new ClassName("org.dataloader", "DataLoader");
    private static final ClassName OBJECTS = new ClassName("java.util", "Objects");
    private static final String DEPRECATED_MESSAGE = "Deprecated in the schema.";

    private static final TypeName CONFLICT = ClassName.bestGuess("kotlin.Nothing");

    /** Above this many properties, equals and toString are flat statements: one chained expression would nest as deep as the model is wide. */
    private static final int FLAT_BODY_THRESHOLD = 32;
    private final KotlinTypes types = new KotlinTypes();

    @Override
    public Language getLanguage() {
        return Language.KOTLIN;
    }

    @Override
    public List<GeneratedFile> emit(Ir ir, Options options) {
        if (options.mode() == Mode.CLIENT) {
            throw new IllegalArgumentException("The Kotlin emitter writes server mode only; mode CLIENT generates Java.");
        }
        Map<String, AbstractType> abstractTypes = new HashMap<>();
        ir.abstractTypes().forEach(type -> abstractTypes.put(type.names().qualifiedName(), type));
        List<GeneratedFile> files = new ArrayList<>();
        for (EnumType type : ir.enums()) {
            files.add(file(type.names().packageName(), type.names().simpleName(), enumType(type, options)));
        }
        for (AbstractType type : ir.abstractTypes()) {
            files.add(file(type.names().packageName(), type.names().simpleName(), interfaceType(type, abstractTypes, options)));
        }
        for (ModelType type : ir.models()) {
            TypeSpec spec = options.modelStyle() == ModelStyle.BEAN ? beanType(type, abstractTypes, options)
                    : dataClass(type, abstractTypes, options);
            files.add(file(type.names().packageName(), type.names().simpleName(), spec));
        }
        for (InputType type : ir.inputs()) {
            files.add(file(type.names().packageName(), type.names().simpleName(), inputType(type, options)));
        }
        for (ResolverContract contract : ir.contracts()) {
            files.add(file(contract.names().packageName(), contract.names().simpleName(), contractType(contract, options)));
        }
        for (NameClass nameClass : ir.nameClasses()) {
            files.add(file(nameClass.packageName(), nameClass.simpleName(), nameObject(nameClass, options)));
        }
        files.sort(Comparator.comparing(GeneratedFile::path));
        return files;
    }

    static String path(String packageName, String simpleName) {
        return packageName.replace('.', '/') + "/" + simpleName + ".kt";
    }

    private static GeneratedFile file(String packageName, String simpleName, TypeSpec spec) {
        String source = FileSpec.builder(packageName, simpleName).addType(spec).indent("    ").build().toString();
        return new GeneratedFile(path(packageName, simpleName), source);
    }

    private static TypeSpec enumType(EnumType type, Options options) {
        TypeSpec.Builder spec = TypeSpec.enumBuilder(type.names().simpleName());
        boolean mapDeprecated = options.directiveAnnotations().containsKey(DEPRECATED_DIRECTIVE);
        documentation(spec, type.docs());
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        for (EnumValue value : type.values()) {
            TypeSpec.Builder constant = TypeSpec.anonymousClassBuilder();
            boolean mappedDeprecated = DeprecatedAnnotationMapping.mapsTo(value.directives(), options,
                    DeprecatedAnnotationMapping.KOTLIN_ANNOTATION);
            documentation(constant, value.docs(), mappedDeprecated);
            if (!value.sdlName().equals(value.name())) {
                constant.addAnnotation(AnnotationSpec.builder(GRAPHQL_FIELD).addMember("%S", value.sdlName()).build());
            }
            if (mapDeprecated) {
                deprecatedDirectiveAnnotations(value.directives(), options).forEach(constant::addAnnotation);
            }
            spec.addEnumConstant(value.name(), constant.build());
        }
        return spec.build();
    }

    private TypeSpec interfaceType(AbstractType type, Map<String, AbstractType> abstractTypes, Options options) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.interfaceBuilder(names.simpleName());
        if (type.sealed()) {
            spec.addModifiers(KModifier.SEALED);
        }
        documentation(spec, type.docs());
        generated(spec, options);
        annotateModel(spec, type.directives(), options);
        if (OpenInterfaceNames.needsSchemaName(type.kind(), names)) {
            graphQLType(spec, names);
        }
        List<Field> accessors = type.fields().stream().filter(field -> field.arguments().isEmpty()).toList();
        if (!accessors.isEmpty() || type.kind() == AbstractType.Kind.OBJECT) {
            spec.addAnnotation(INTROSPECTED);
        }
        Set<String> inherited = inheritedProperties(type.implemented(), abstractTypes);
        for (Names implemented : type.implemented()) {
            extend(spec, KotlinTypes.className(implemented.packageName(), implemented.simpleName()));
        }
        Map<String, TypeName> inheritedTypes = inheritedPropertyTypes(type.implemented(), abstractTypes);
        for (Field field : accessors) {
            if (redundant(type, field, inheritedTypes, abstractTypes, options)) {
                continue;
            }
            PropertySpec.Builder property = PropertySpec.builder(field.name(), types.component(field));
            if (inherited.contains(field.name())) {
                property.addModifiers(KModifier.OVERRIDE);
            }
            graphQlField(property, field.sdlName(), field.name());
            documentation(property, field.docs());
            getterAnnotations(field, type.implemented(), abstractTypes, options, true).forEach(property::addAnnotation);
            spec.addProperty(property.build());
        }
        return spec.build();
    }

    private static void graphQlField(PropertySpec.Builder property, String sdlName, String name) {
        if (!sdlName.equals(name)) {
            property.addAnnotation(AnnotationSpec.builder(GRAPHQL_FIELD).useSiteTarget(AnnotationSpec.UseSiteTarget.GET)
                    .addMember("%S", sdlName).build());
        }
    }

    /**
     * Whether an interface property only repeats a property that a super-interface already declares with the same type, and is
     * left out. A description or a deprecation does not keep it, and neither does a mapped directive annotation when the interface
     * is a pure schema interface: repeating the property gives an implementing class several overridden declarations of one
     * property, which Micronaut's introspection writes twice and fails to load with a duplicate metadata method, and the
     * annotation still reaches every implementing property because {@code getterAnnotations} collects it from the interface chain.
     * An interface that {@code interfaceTypes} generates from an object type is bound itself, so its own property metadata is the
     * only source of its guards: it keeps a repeated property that has a mapped annotation of its own or of its interface chain.
     */
    private boolean redundant(AbstractType type, Field field, Map<String, TypeName> inheritedTypes,
            Map<String, AbstractType> abstractTypes, Options options) {
        return types.component(field).equals(inheritedTypes.get(field.name()))
                && (type.kind() != AbstractType.Kind.OBJECT
                        || getterAnnotations(field, type.implemented(), abstractTypes, options, false).isEmpty());
    }

    private Map<String, TypeName> inheritedPropertyTypes(List<Names> supertypes, Map<String, AbstractType> abstractTypes) {
        Map<String, TypeName> found = new HashMap<>();
        List<Names> pending = new ArrayList<>(supertypes);
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            Names next = pending.remove(pending.size() - 1);
            AbstractType abstractType = abstractTypes.get(next.qualifiedName());
            if (abstractType != null && seen.add(next.qualifiedName())) {
                abstractType.fields().stream().filter(field -> field.arguments().isEmpty())
                        .forEach(field -> found.merge(field.name(), types.component(field), (first, second) -> first.equals(second) ? first : CONFLICT));
                pending.addAll(abstractType.implemented());
            }
        }
        return found;
    }

    private TypeSpec dataClass(ModelType type, Map<String, AbstractType> abstractTypes, Options options) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName());
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        graphQLType(spec, names);
        List<Field> components = type.fields().stream().filter(field -> field.arguments().isEmpty()).toList();
        classDocumentation(spec, type.docs(), components);
        Set<String> inherited = inheritedProperties(supertypes(type), abstractTypes);
        supertypes(type).forEach(supertype -> extend(spec, KotlinTypes.className(supertype.packageName(), supertype.simpleName())));
        addModelInterfaces(spec, options, supertypes(type));
        if (components.isEmpty()) {
            return spec.build();
        }
        spec.addModifiers(KModifier.DATA);
        FunSpec.Builder constructor = FunSpec.constructorBuilder();
        for (Field field : components) {
            ParameterSpec.Builder parameter = ParameterSpec.builder(field.name(), types.component(field));
            deprecatedDirectiveAnnotations(field.directives(), options).forEach(parameter::addAnnotation);
            constructor.addParameter(parameter.build());
            PropertySpec.Builder property = PropertySpec.builder(field.name(), types.component(field)).initializer("%N", field.name());
            graphQlField(property, field.sdlName(), field.name());
            if (inherited.contains(field.name())) {
                property.addModifiers(KModifier.OVERRIDE);
            }
            getterAnnotations(field, supertypes(type), abstractTypes, options, false).forEach(property::addAnnotation);
            if (field.docs().deprecation() != null && !DeprecatedAnnotationMapping.mapsTo(field.directives(), options,
                    DeprecatedAnnotationMapping.KOTLIN_ANNOTATION)) {
                property.addAnnotation(deprecated(field.docs()));
            }
            spec.addProperty(property.build());
        }
        spec.primaryConstructor(constructor.build());
        return spec.build();
    }

    private TypeSpec beanType(ModelType type, Map<String, AbstractType> abstractTypes, Options options) {
        Names names = type.names();
        boolean open = options.modelFinality() == ModelFinality.OPEN;
        TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName());
        if (open) {
            spec.addModifiers(KModifier.OPEN);
        }
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        graphQLType(spec, names);
        documentation(spec, type.docs());
        Set<String> inherited = inheritedProperties(supertypes(type), abstractTypes);
        supertypes(type).forEach(supertype -> extend(spec, KotlinTypes.className(supertype.packageName(), supertype.simpleName())));
        addModelInterfaces(spec, options, supertypes(type));
        List<Field> properties = type.fields().stream().filter(field -> field.arguments().isEmpty()).toList();
        for (Field field : properties) {
            TypeName propertyType = types.component(field);
            PropertySpec.Builder property = PropertySpec.builder(field.name(), propertyType).mutable(true);
            graphQlField(property, field.sdlName(), field.name());
            if (inherited.contains(field.name())) {
                property.addModifiers(KModifier.OVERRIDE);
                if (open) {
                    property.addModifiers(KModifier.FINAL);
                }
            }
            if (propertyType.isNullable()) {
                property.initializer("null");
            } else if (primitiveDefault(propertyType) != null) {
                property.initializer(primitiveDefault(propertyType));
            } else {
                property.addModifiers(KModifier.LATEINIT);
            }
            documentation(property, field.docs());
            getterAnnotations(field, supertypes(type), abstractTypes, options, true).forEach(property::addAnnotation);
            spec.addProperty(property.build());
        }
        if (options.beanConstructor() == BeanConstructor.ALL_ARGS && !properties.isEmpty()) {
            // an explicit empty primary constructor keeps the no-arg constructor that a secondary one would remove
            spec.primaryConstructor(FunSpec.constructorBuilder().build());
            FunSpec.Builder all = FunSpec.constructorBuilder().callThisConstructor(new CodeBlock[0]);
            for (Field field : properties) {
                all.addParameter(field.name(), types.component(field));
                all.addStatement("this.%N = %N", field.name(), field.name());
            }
            spec.addFunction(all.build());
        }
        ClassName self = KotlinTypes.className(names.packageName(), names.simpleName());
        spec.addFunction(equals(self, properties, open));
        spec.addFunction(hashCode(properties));
        spec.addFunction(toString(names, properties));
        return spec.build();
    }

    private static FunSpec equals(ClassName self, List<Field> properties, boolean open) {
        FunSpec.Builder equals = FunSpec.builder("equals").addModifiers(KModifier.OVERRIDE)
                .addParameter("other", new ClassName("kotlin", "Any").copy(true, List.of()))
                .returns(KotlinTypes.BOOLEAN)
                .beginControlFlow("if (this === other)").addStatement("return true").endControlFlow();
        if (open) {
            equals.beginControlFlow("if (other == null || this::class != other::class)").addStatement("return false").endControlFlow()
                    .addStatement("val that = other as %T", self);
        } else {
            equals.beginControlFlow("if (other !is %T)", self).addStatement("return false").endControlFlow();
        }
        String that = open ? "that" : "other";
        if (properties.size() > FLAT_BODY_THRESHOLD) {
            for (Field property : properties) {
                equals.beginControlFlow("if (!%T.equals(this.%N, %L.%N))", OBJECTS, property.name(), that, property.name())
                        .addStatement("return false").endControlFlow();
            }
            return equals.addStatement("return true").build();
        }
        CodeBlock.Builder compared = CodeBlock.builder().add("return ");
        for (int i = 0; i < properties.size(); i++) {
            compared.add(i == 0 ? "" : " && ").add("%T.equals(this.%N, %L.%N)", OBJECTS, properties.get(i).name(), that, properties.get(i).name());
        }
        if (properties.isEmpty()) {
            compared.add("true");
        }
        return equals.addStatement("%L", compared.build()).build();
    }

    private static FunSpec hashCode(List<Field> properties) {
        CodeBlock.Builder hashed = CodeBlock.builder().add("return %T.hash(", OBJECTS);
        for (int i = 0; i < properties.size(); i++) {
            hashed.add(i == 0 ? "%N" : ", %N", properties.get(i).name());
        }
        return FunSpec.builder("hashCode").addModifiers(KModifier.OVERRIDE).returns(KotlinTypes.INT)
                .addStatement("%L", hashed.add(")").build()).build();
    }

    private static FunSpec toString(Names names, List<Field> properties) {
        if (properties.size() > FLAT_BODY_THRESHOLD) {
            CodeBlock.Builder body = CodeBlock.builder().beginControlFlow("return buildString")
                    .addStatement("append(%S)", names.simpleName() + "{");
            for (int i = 0; i < properties.size(); i++) {
                body.addStatement("append(%S)", (i == 0 ? "" : ", ") + properties.get(i).name() + "=")
                        .addStatement("append(this@%N.%N)", names.simpleName(), properties.get(i).name());
            }
            body.addStatement("append(%S)", "}").endControlFlow();
            return FunSpec.builder("toString").addModifiers(KModifier.OVERRIDE).returns(KotlinTypes.STRING).addCode(body.build()).build();
        }
        CodeBlock.Builder printed = CodeBlock.builder().add("return %S", names.simpleName() + "{");
        for (int i = 0; i < properties.size(); i++) {
            printed.add(" + %S + %N", (i == 0 ? "" : ", ") + properties.get(i).name() + "=", properties.get(i).name());
        }
        return FunSpec.builder("toString").addModifiers(KModifier.OVERRIDE).returns(KotlinTypes.STRING)
                .addStatement("%L", printed.add(" + %S", "}").build()).build();
    }

    private TypeSpec inputType(InputType type, Options options) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName());
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        List<Field> documented = new ArrayList<>(type.fields().size());
        for (InputField field : type.fields()) {
            documented.add(new Field(field.sdlName(), field.name(), field.type(), false, List.of(), field.docs(), field.directives(),
                    field.origin()));
        }
        classDocumentation(spec, type.docs(), documented);
        addModelInterfaces(spec, options, List.of());
        if (type.fields().isEmpty()) {
            return spec.build();
        }
        spec.addModifiers(KModifier.DATA);
        FunSpec.Builder constructor = FunSpec.constructorBuilder();
        for (InputField field : type.fields()) {
            TypeName componentType = field.omission() ? omissionValue(field.type()) : types.component(field.type());
            ParameterSpec.Builder parameter = ParameterSpec.builder(field.name(), componentType);
            if (field.omission()) {
                parameter.defaultValue("%T.omitted()", ARGUMENT_VALUE);
            } else if (componentType.isNullable()) {
                parameter.defaultValue("null");
            }
            deprecatedDirectiveAnnotations(field.directives(), options).forEach(parameter::addAnnotation);
            constructor.addParameter(parameter.build());
            PropertySpec.Builder property = PropertySpec.builder(field.name(), componentType).initializer("%N", field.name())
                    .mutable(options.inputStyle() == InputStyle.BEAN);
            graphQlField(property, field.sdlName(), field.name());
            directiveAnnotations(field.directives(), options, "get", false).forEach(property::addAnnotation);
            if (field.docs().deprecation() != null && !DeprecatedAnnotationMapping.mapsTo(field.directives(), options,
                    DeprecatedAnnotationMapping.KOTLIN_ANNOTATION)) {
                property.addAnnotation(deprecated(field.docs()));
            }
            spec.addProperty(property.build());
        }
        return spec.primaryConstructor(constructor.build()).build();
    }

    private TypeName omissionValue(TypeRef type) {
        return ParameterizedTypeName.get(ARGUMENT_VALUE, types.wrapped(type));
    }

    private TypeSpec contractType(ResolverContract contract, Options options) {
        Names names = contract.names();
        TypeSpec.Builder spec = TypeSpec.interfaceBuilder(names.simpleName());
        spec.addKdoc("The resolver contract of %L.\n", names.sdlName().contains(".")
                ? "the field " + names.sdlName()
                : (contract.source() == null ? "the root type " : "the type ") + names.sdlName());
        generated(spec, options);
        spec.addAnnotation(SUPPRESS_WILDCARDS);
        options.contractAnnotations().forEach(text -> spec.addAnnotation(annotation(AnnotationTemplate.parse(text), null)));
        ClassName marker = KotlinTypes.of(contract.marker());
        TypeName source = contract.source() == null ? null : KotlinTypes.of(contract.source());
        boolean mapDeprecated = options.directiveAnnotations().containsKey(DEPRECATED_DIRECTIVE);
        extend(spec, source == null ? marker : ParameterizedTypeName.get(marker, source));
        for (ContractMethod method : contract.methods()) {
            boolean generic = method.wrapper().shape() == Wrapper.Shape.GENERIC;
            boolean subscription = contract.operation() == Operation.SUBSCRIPTION;
            boolean wrapped = generic || method.result() != ResultShape.NONE || method.optional();
            TypeName returned;
            if (generic) {
                returned = ParameterizedTypeName.get(KotlinTypes.of(method.wrapper().className()),
                        subscription ? types.wrapped(method.returns()) : types.returned(method));
            } else {
                returned = wrapped ? types.returned(method) : types.component(method.returns());
            }
            FunSpec.Builder builder = FunSpec.builder(method.name()).addModifiers(KModifier.ABSTRACT).returns(returned);
            if (method.wrapper().shape() == Wrapper.Shape.SUSPEND) {
                builder.addModifiers(KModifier.SUSPEND);
                builder.addAnnotation(AnnotationSpec.builder(SUPPRESS_WILDCARDS).addMember("suppress = %L", false).build());
            }
            boolean mappedDeprecated = DeprecatedAnnotationMapping.mapsTo(method.directives(), options,
                    DeprecatedAnnotationMapping.KOTLIN_ANNOTATION);
            documentation(builder, method.docs(), mappedDeprecated);
            if (ContractCoordinates.required(contract)) {
                builder.addAnnotation(AnnotationSpec.builder(SCHEMA_COORDINATE).addMember("%S", method.coordinate().toString()).build());
            }
            directiveAnnotations(method.directives(), options, null).forEach(builder::addAnnotation);
            String sourceName = source == null ? null : parameterName("source", method, null);
            if (source != null) {
                builder.addParameter(sourceName, source);
            }
            for (Argument argument : method.arguments()) {
                ParameterSpec.Builder parameter = ParameterSpec.builder(argument.name(), types.component(argument.type()));
                if (!argument.sdlName().equals(argument.name())) {
                    parameter.addAnnotation(AnnotationSpec.builder(GRAPHQL_ARGUMENT).addMember("%S", argument.sdlName()).build());
                }
                if (mapDeprecated) {
                    if (DeprecatedAnnotationMapping.mapsTo(argument.directives(), options,
                            DeprecatedAnnotationMapping.KOTLIN_ANNOTATION)) {
                        builder.addKdoc("@param %L %L\n", argument.name(), argument.docs().deprecation().reason());
                    } else {
                        deprecatedDirectiveAnnotations(argument.directives(), options).forEach(parameter::addAnnotation);
                    }
                }
                builder.addParameter(parameter.build());
            }
            for (DataLoaderParameter loader : method.dataLoaders()) {
                builder.addParameter(loader.name(), ParameterizedTypeName.get(DATA_LOADER, types.component(loader.key()),
                        types.component(loader.value())));
            }
            if (method.environment()) {
                builder.addParameter(parameterName("environment", method, sourceName), ENVIRONMENT);
            }
            if (method.throwsException()) {
                builder.addAnnotation(AnnotationSpec.builder(THROWS).addMember("%T::class", EXCEPTION).build());
            }
            spec.addFunction(builder.build());
        }
        return spec.build();
    }

    private static TypeSpec nameObject(NameClass nameClass, Options options) {
        TypeSpec.Builder spec = TypeSpec.objectBuilder(nameClass.simpleName());
        generated(spec, options);
        for (NameConstant constant : nameClass.constants()) {
            spec.addProperty(PropertySpec.builder(constant.name(), KotlinTypes.STRING, KModifier.CONST)
                    .initializer("%S", constant.value()).build());
        }
        return spec.build();
    }

    /** Adds the interfaces of the option {@code modelInterfaces} after the supertypes that the schema implies, each one once. */
    private static void addModelInterfaces(TypeSpec.Builder spec, Options options, List<Names> implied) {
        Set<String> added = new HashSet<>();
        implied.forEach(name -> added.add(name.qualifiedName()));
        options.modelInterfaces().stream().filter(added::add).forEach(name -> extend(spec, KotlinTypes.className(name)));
    }

    private static void extend(TypeSpec.Builder spec, TypeName supertype) {
        spec.addSuperinterface(supertype, CodeBlock.of(""));
    }

    private static List<Names> supertypes(ModelType type) {
        List<Names> supertypes = new ArrayList<>(type.implemented());
        supertypes.addAll(type.memberOf());
        return supertypes;
    }

    private static Set<String> inheritedProperties(List<Names> supertypes, Map<String, AbstractType> abstractTypes) {
        Set<String> properties = new HashSet<>();
        List<Names> pending = new ArrayList<>(supertypes);
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            Names next = pending.remove(pending.size() - 1);
            AbstractType found = abstractTypes.get(next.qualifiedName());
            if (found != null && seen.add(next.qualifiedName())) {
                found.fields().stream().filter(field -> field.arguments().isEmpty()).forEach(field -> properties.add(field.name()));
                pending.addAll(found.implemented());
            }
        }
        return properties;
    }

    // Introspection does not inherit annotations from an interface getter, so the property carries those of every same-named interface
    // field. Across the levels of a parent chain the nearest declaration wins per annotation type; siblings at one level never hide each
    // other, so differing values of one type are all kept and a non-repeatable annotation fails at compile time instead of dropping a guard.
    private static List<AnnotationSpec> getterAnnotations(Field field, List<Names> supertypes, Map<String, AbstractType> abstractTypes,
            Options options, boolean deprecated) {
        List<AnnotationSpec> annotations = new ArrayList<>(directiveAnnotations(field.directives(), options, "get", deprecated));
        Set<String> taken = new HashSet<>();
        annotations.forEach(spec -> taken.add(spec.getTypeName().toString()));
        List<Names> level = nearest(supertypes, abstractTypes);
        Set<String> seen = new HashSet<>();
        while (!level.isEmpty()) {
            List<Names> next = new ArrayList<>();
            Set<String> added = new HashSet<>();
            for (Names names : level) {
                AbstractType found = abstractTypes.get(names.qualifiedName());
                if (found == null || !seen.add(names.qualifiedName())) {
                    continue;
                }
                for (Field declared : found.fields()) {
                    if (declared.arguments().isEmpty() && declared.name().equals(field.name())) {
                        for (AnnotationSpec spec : directiveAnnotations(declared.directives(), options, "get", deprecated)) {
                            if (!taken.contains(spec.getTypeName().toString()) && !annotations.contains(spec)) {
                                annotations.add(spec);
                                added.add(spec.getTypeName().toString());
                            }
                        }
                    }
                }
                next.addAll(found.implemented());
            }
            taken.addAll(added);
            level = nearest(next, abstractTypes);
        }
        return annotations;
    }

    private static List<Names> nearest(List<Names> supertypes, Map<String, AbstractType> abstractTypes) {
        Set<String> ancestors = new HashSet<>();
        List<Names> pending = new ArrayList<>();
        for (Names names : supertypes) {
            AbstractType found = abstractTypes.get(names.qualifiedName());
            if (found != null) {
                pending.addAll(found.implemented());
            }
        }
        while (!pending.isEmpty()) {
            Names next = pending.remove(pending.size() - 1);
            AbstractType found = abstractTypes.get(next.qualifiedName());
            if (ancestors.add(next.qualifiedName()) && found != null) {
                pending.addAll(found.implemented());
            }
        }
        return supertypes.stream().filter(names -> !ancestors.contains(names.qualifiedName())).collect(Collectors.toList());
    }

    private static String primitiveDefault(TypeName type) {
        if (type instanceof ClassName className && className.getPackageName().equals("kotlin")) {
            return switch (className.getSimpleName()) {
                case "Int", "Short", "Byte" -> "0";
                case "Long" -> "0L";
                case "Double" -> "0.0";
                case "Float" -> "0.0f";
                case "Boolean" -> "false";
                case "Char" -> "'\\u0000'";
                default -> null;
            };
        }
        return null;
    }

    private static void graphQLType(TypeSpec.Builder spec, Names names) {
        if (!names.sdlName().equals(names.simpleName())) {
            spec.addAnnotation(AnnotationSpec.builder(GRAPHQL_TYPE).addMember("name = %S", names.sdlName()).build());
        }
    }

    private static void annotateModel(TypeSpec.Builder spec, List<AppliedDirective> directives, Options options) {
        options.modelAnnotations().forEach(text -> spec.addAnnotation(annotation(AnnotationTemplate.parse(text), null)));
        directiveAnnotations(directives, options, null).forEach(spec::addAnnotation);
    }

    private static List<AnnotationSpec> directiveAnnotations(List<AppliedDirective> directives, Options options, String target) {
        return directiveAnnotations(directives, options, target, true);
    }

    private static List<AnnotationSpec> directiveAnnotations(List<AppliedDirective> directives, Options options, String target,
            boolean deprecated) {
        List<AnnotationSpec> specs = new ArrayList<>();
        for (AppliedDirective directive : directives) {
            if (!deprecated && directive.name().equals(DEPRECATED_DIRECTIVE)) {
                continue;
            }
            String text = options.directiveAnnotations().get(directive.name());
            if (text != null) {
                specs.add(annotation(AnnotationTemplate.parse(text).resolve(directive.arguments()), target));
            }
        }
        return specs;
    }

    private static List<AnnotationSpec> deprecatedDirectiveAnnotations(List<AppliedDirective> directives, Options options) {
        String text = options.directiveAnnotations().get(DEPRECATED_DIRECTIVE);
        if (text == null) {
            return List.of();
        }
        AnnotationTemplate template = null;
        List<AnnotationSpec> specs = null;
        for (AppliedDirective directive : directives) {
            if (directive.name().equals(DEPRECATED_DIRECTIVE)) {
                if (template == null) {
                    template = AnnotationTemplate.parse(text);
                }
                if (specs == null) {
                    specs = new ArrayList<>();
                }
                specs.add(annotation(template.resolve(directive.arguments()), null));
            }
        }
        return specs == null ? List.of() : specs;
    }

    private static AnnotationSpec annotation(AnnotationTemplate template, String target) {
        AnnotationSpec.Builder builder = AnnotationSpec.builder(KotlinTypes.of(template.getClassName()));
        if (target != null) {
            builder.useSiteTarget(target.equals("get") ? AnnotationSpec.UseSiteTarget.GET : AnnotationSpec.UseSiteTarget.PROPERTY);
        }
        List<AnnotationTemplate.Member> members = template.getMembers();
        for (AnnotationTemplate.Member member : members) {
            String value = KotlinSyntax.annotationValue(member.value());
            if (members.size() == 1 && member.name().equals("value") && !value.startsWith("[")) {
                builder.addMember("%L", value);
            } else {
                builder.addMember("%L = %L", member.name(), value);
            }
        }
        return builder.build();
    }

    private static String parameterName(String base, ContractMethod method, String taken) {
        String name = base;
        while (true) {
            String candidate = name;
            if (method.arguments().stream().noneMatch(it -> it.name().equals(candidate)) && !candidate.equals(taken)) {
                return candidate;
            }
            name = "_" + name;
        }
    }

    private static AnnotationSpec deprecated(Docs docs) {
        String reason = KotlinSyntax.unescapeDocumentation(docs.deprecation().reason());
        return AnnotationSpec.builder(DEPRECATED).addMember("%S", reason.isEmpty() ? DEPRECATED_MESSAGE : reason).build();
    }

    private static void generated(TypeSpec.Builder spec, Options options) {
        if (!options.generatedAnnotation().isEmpty()) {
            spec.addAnnotation(AnnotationSpec.builder(KotlinTypes.className(options.generatedAnnotation()))
                    .addMember("%S", GENERATOR).build());
        }
    }

    private static void documentation(TypeSpec.Builder builder, Docs docs) {
        documentation(builder, docs, false);
    }

    private static void documentation(TypeSpec.Builder builder, Docs docs, boolean mappedDeprecated) {
        if (docs.description() != null) {
            builder.addKdoc("%L\n", docs.description());
        }
        if (docs.deprecation() != null) {
            if (mappedDeprecated) {
                if (docs.description() != null) {
                    builder.addKdoc("\n");
                }
                builder.addKdoc("@deprecated %L\n", docs.deprecation().reason());
            } else {
                builder.addAnnotation(deprecated(docs));
            }
        }
    }

    private static void documentation(PropertySpec.Builder builder, Docs docs) {
        if (docs.description() != null) {
            builder.addKdoc("%L\n", docs.description());
        }
        if (docs.deprecation() != null) {
            builder.addAnnotation(deprecated(docs));
        }
    }

    private static void documentation(FunSpec.Builder builder, Docs docs, boolean mappedDeprecated) {
        if (docs.description() != null) {
            builder.addKdoc("%L\n", docs.description());
        }
        if (docs.deprecation() != null) {
            if (mappedDeprecated) {
                if (docs.description() != null) {
                    builder.addKdoc("\n");
                }
                builder.addKdoc("@deprecated %L\n", docs.deprecation().reason());
            } else {
                builder.addAnnotation(deprecated(docs));
            }
        }
    }

    private static void classDocumentation(TypeSpec.Builder spec, Docs docs, List<Field> components) {
        if (docs.description() != null) {
            spec.addKdoc("%L\n", docs.description());
        }
        boolean separated = docs.description() == null;
        for (Field field : components) {
            String text = componentText(field.docs());
            if (text != null) {
                if (!separated) {
                    spec.addKdoc("\n");
                    separated = true;
                }
                spec.addKdoc("@property %L %L\n", field.name(), text);
            }
        }
        if (docs.deprecation() != null) {
            spec.addAnnotation(deprecated(docs));
        }
    }

    private static String componentText(Docs docs) {
        String reason = docs.deprecation() == null ? null : "Deprecated: " + docs.deprecation().reason();
        if (docs.description() == null) {
            return reason;
        }
        return reason == null ? docs.description() : docs.description() + "\n" + reason;
    }
}

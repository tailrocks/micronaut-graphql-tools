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

import io.micronaut.graphql.tools.codegen.internal.BeanAccessors;
import io.micronaut.graphql.tools.codegen.internal.InjectedParameterNames;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Argument;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod.DataLoaderParameter;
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
import io.micronaut.graphql.tools.codegen.ir.shared.ResultShape;
import io.micronaut.graphql.tools.codegen.ir.shared.Docs;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.Operation;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.ir.shared.Wrapper;
import io.micronaut.sourcegen.javapoet.AnnotationSpec;
import io.micronaut.sourcegen.javapoet.ClassName;
import io.micronaut.sourcegen.javapoet.FieldSpec;
import io.micronaut.sourcegen.javapoet.JavaFile;
import io.micronaut.sourcegen.javapoet.MethodSpec;
import io.micronaut.sourcegen.javapoet.ParameterSpec;
import io.micronaut.sourcegen.javapoet.ParameterizedTypeName;
import io.micronaut.sourcegen.javapoet.TypeName;
import io.micronaut.sourcegen.javapoet.TypeSpec;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The Java emitter: writes the enums, the unions and interfaces (as sealed interfaces where the IR seals them), the object
 * models and the input types (as records) and the name classes of the IR with the JavaPoet fork of sourcegen, and one {@code package-info.java} for each package that holds a generated type. Output is Java 17 source, UTF-8,
 * {@code \n} line endings and one newline at the end. The models of a client mode IR are written by {@link ClientEmitter}.
 *
 * <p>The same class is the Groovy emitter ({@code groovy} set): the files have the extension {@code .groovy}, every type carries
 * {@code @CompileStatic}, an interface declares getters, and the models and inputs are classes with properties
 * ({@link GroovyClasses}).</p>
 */
final class JavaEmitter implements Emitter {

    static final ClassName DEPRECATED = ClassName.get(Deprecated.class);
    static final ClassName INTROSPECTED = ClassName.get("io.micronaut.core.annotation", "Introspected");
    static final ClassName SCHEMA_COORDINATE = ClassName.get("io.micronaut.graphql.tools.annotation", "GraphQLSchemaCoordinate");
    static final ClassName GRAPHQL_FIELD = ClassName.get("io.micronaut.graphql.tools.annotation", "GraphQLField");
    static final ClassName GRAPHQL_ARGUMENT = ClassName.get("io.micronaut.graphql.tools.annotation", "GraphQLArgument");
    static final ClassName GRAPHQL_TYPE = ClassName.get("io.micronaut.graphql.tools.annotation", "GraphQLType");
    private static final String DEPRECATED_DIRECTIVE = "deprecated";
    private static final String GENERATOR = "io.micronaut.graphql.tools.codegen";
    private static final ClassName STRING = ClassName.get(String.class);
    private static final ClassName ACCESSORS_STYLE = ClassName.get("io.micronaut.core.annotation", "AccessorsStyle");
    private static final ClassName ARGUMENT_VALUE = ClassName.get("io.micronaut.graphql.tools.input", "ArgumentValue");
    private static final ClassName CREATOR = ClassName.get("io.micronaut.core.annotation", "Creator");
    private static final ClassName ENVIRONMENT = ClassName.get("graphql.schema", "DataFetchingEnvironment");
    private static final ClassName DATA_LOADER = ClassName.get("org.dataloader", "DataLoader");
    private static final ClassName COMPILE_STATIC = ClassName.get("groovy.transform", "CompileStatic");
    private static final String JSPECIFY = "org.jspecify.annotations";

    private final boolean groovy;
    private final JavaLangCollisions collisions;

    JavaEmitter() {
        this(false, null);
    }

    JavaEmitter(boolean groovy) {
        this(groovy, null);
    }

    JavaEmitter(boolean groovy, JavaLangCollisions collisions) {
        this.groovy = groovy;
        this.collisions = collisions;
    }

    @Override
    public Language getLanguage() {
        return groovy ? Language.GROOVY : Language.JAVA;
    }

    @Override
    public List<GeneratedFile> emit(Ir ir, Options options) {
        if (options.mode() == Mode.CLIENT) {
            return new ClientEmitter().emit(ir, options, collisions);
        }
        List<GeneratedFile> files = new ArrayList<>();
        TreeSet<String> packages = new TreeSet<>();
        TreeSet<String> modelPackages = new TreeSet<>();
        // A bean, and a Groovy input, is built through a no-arg constructor and has fields that start null, so a package that holds one is never null-marked.
        TreeSet<String> beanPackages = new TreeSet<>();
        boolean beanModels = options.modelStyle() == ModelStyle.BEAN;
        for (EnumType type : ir.enums()) {
            Names names = type.names();
            files.add(new GeneratedFile(path(names.packageName(), names.simpleName(), groovy), enumFile(type, options)));
            packages.add(names.packageName());
        }
        Set<String> permitted = permittedNames(ir);
        for (AbstractType type : ir.abstractTypes()) {
            Names names = type.names();
            files.add(new GeneratedFile(path(names.packageName(), names.simpleName(), groovy),
                    interfaceFile(type, permitted.contains(qualified(names)), options)));
            packages.add(names.packageName());
            modelPackages.add(names.packageName());
        }
        Map<String, AbstractType> abstractsByName = new HashMap<>();
        ir.abstractTypes().forEach(type -> abstractsByName.put(qualified(type.names()), type));
        for (ModelType type : ir.models()) {
            Names names = type.names();
            if (groovy) {
                files.add(new GeneratedFile(path(names.packageName(), names.simpleName(), true),
                        source(names.packageName(), GroovyClasses.model(type, abstractsByName, options, beanModels))));
                packages.add(names.packageName());
                modelPackages.add(names.packageName());
                if (beanModels) {
                    beanPackages.add(names.packageName());
                }
                continue;
            }
            String source = beanModels
                    ? beanFile(type, abstractsByName, options, permitted.contains(qualified(names))) : recordFile(type, options);
            files.add(new GeneratedFile(path(names.packageName(), names.simpleName(), groovy), source));
            packages.add(names.packageName());
            modelPackages.add(names.packageName());
            if (beanModels) {
                beanPackages.add(names.packageName());
            }
        }
        for (InputType type : ir.inputs()) {
            Names names = type.names();
            files.add(new GeneratedFile(path(names.packageName(), names.simpleName(), groovy), inputFile(type, options)));
            packages.add(names.packageName());
            modelPackages.add(names.packageName());
            if (groovy || options.inputStyle() == InputStyle.BEAN) {
                beanPackages.add(names.packageName());
            }
        }
        for (ResolverContract contract : ir.contracts()) {
            Names names = contract.names();
            files.add(new GeneratedFile(path(names.packageName(), names.simpleName(), groovy), contractFile(contract, options)));
            packages.add(names.packageName());
        }
        for (NameClass nameClass : ir.nameClasses()) {
            files.add(new GeneratedFile(path(nameClass.packageName(), nameClass.simpleName(), groovy), nameClassFile(nameClass, options)));
            packages.add(nameClass.packageName());
        }
        for (String packageName : packages) {
            boolean nullMarked = modelPackages.contains(packageName) && !beanPackages.contains(packageName);
            files.add(new GeneratedFile(path(packageName, "package-info", groovy), packageInfo(packageName, nullMarked, options)));
        }
        files.sort(Comparator.comparing(GeneratedFile::path));
        return files;
    }

    private static String qualified(Names names) {
        return names.qualifiedName();
    }

    private static Set<String> permittedNames(Ir ir) {
        Set<String> permitted = new HashSet<>();
        for (AbstractType type : ir.abstractTypes()) {
            if (type.sealed()) {
                type.members().forEach(member -> permitted.add(qualified(member)));
            }
        }
        return permitted;
    }

    static String path(String packageName, String simpleName) {
        return path(packageName, simpleName, false);
    }

    private static String path(String packageName, String simpleName, boolean groovy) {
        return packageName.replace('.', '/') + "/" + simpleName + (groovy ? ".groovy" : ".java");
    }

    private String source(String packageName, TypeSpec.Builder spec) {
        if (groovy) {
            spec.addAnnotation(COMPILE_STATIC);
        }
        String source = write(packageName, spec, false, collisions);
        return groovy ? GroovyClasses.typeAnnotationsBeforeNames(source) : source;
    }

    private String enumFile(EnumType type, Options options) {
        TypeSpec.Builder spec = TypeSpec.enumBuilder(type.names().simpleName()).addModifiers(Modifier.PUBLIC);
        boolean mapDeprecated = options.directiveAnnotations().containsKey(DEPRECATED_DIRECTIVE);
        documentation(spec, type.docs());
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        for (EnumValue value : type.values()) {
            TypeSpec.Builder constant = TypeSpec.anonymousClassBuilder("");
            boolean mappedDeprecated = DeprecatedAnnotationMapping.mapsTo(value.directives(), options,
                    DeprecatedAnnotationMapping.JAVA_ANNOTATION);
            documentation(constant, value.docs(), mappedDeprecated);
            if (!value.sdlName().equals(value.name())) {
                constant.addAnnotation(graphQlField(value.sdlName()));
            }
            if (mapDeprecated) {
                deprecatedDirectiveAnnotations(value.directives(), options).forEach(constant::addAnnotation);
            }
            spec.addEnumConstant(value.name(), constant.build());
        }
        return source(type.names().packageName(), spec);
    }

    static String packageInfo(String packageName, boolean holdsModels, Options options) {
        if (holdsModels && options.nullableAnnotation().startsWith(JSPECIFY + ".")) {
            return "@NullMarked\npackage " + packageName + ";\n\nimport " + JSPECIFY + ".NullMarked;\n";
        }
        return "package " + packageName + ";\n";
    }

    private String interfaceFile(AbstractType type, boolean permitted, Options options) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.interfaceBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC);
        if (type.sealed()) {
            spec.addModifiers(Modifier.SEALED);
            for (Names member : type.members()) {
                spec.addPermittedSubclass(ClassName.get(member.packageName(), member.simpleName()));
            }
        } else if (permitted) {
            spec.addModifiers(Modifier.NON_SEALED);
        }
        documentation(spec, type.docs());
        generated(spec, options);
        annotateModel(spec, type.directives(), options);
        if (OpenInterfaceNames.needsSchemaName(type.kind(), names)) {
            spec.addAnnotation(AnnotationSpec.builder(GRAPHQL_TYPE).addMember("name", "$S", names.sdlName()).build());
        }
        List<Field> accessors = type.fields().stream().filter(field -> field.arguments().isEmpty()).toList();
        boolean bean = BeanAccessors.getterInterface(type, options);
        if (!accessors.isEmpty() || type.kind() == AbstractType.Kind.OBJECT) {
            spec.addAnnotation(INTROSPECTED);
            if (!bean) {
                spec.addAnnotation(AnnotationSpec.builder(ACCESSORS_STYLE).addMember("readPrefixes", "$S", "").build());
            }
        }
        for (Names implemented : type.implemented()) {
            spec.addSuperinterface(ClassName.get(implemented.packageName(), implemented.simpleName()));
        }
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), groovy);
        for (Field field : accessors) {
            MethodSpec.Builder accessor = MethodSpec.methodBuilder(bean ? getter(field.name()) : field.name())
                    .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                    .returns(types.component(field));
            boolean mappedDeprecated = DeprecatedAnnotationMapping.mapsTo(field.directives(), options,
                    DeprecatedAnnotationMapping.JAVA_ANNOTATION);
            documentation(accessor, field.docs(), mappedDeprecated);
            // the introspection names the property after the accessor (getIOSVersion is IOSVersion, Upper() is upper), so an accessor
            // that renames it says so
            boolean renames = bean ? getterChangesPropertyName(field) : !field.name().equals(BeanAccessors.decapitalize(field.name()));
            if (!field.sdlName().equals(field.name()) || renames) {
                accessor.addAnnotation(graphQlField(field.sdlName()));
            }
            directiveAnnotations(field.directives(), options).forEach(accessor::addAnnotation);
            spec.addMethod(accessor.build());
        }
        return source(names.packageName(), spec);
    }

    private String recordFile(ModelType type, Options options) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.recordBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC);
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        if (!names.sdlName().equals(names.simpleName())) {
            spec.addAnnotation(AnnotationSpec.builder(GRAPHQL_TYPE).addMember("name", "$S", names.sdlName()).build());
        }
        List<Field> components = type.fields().stream().filter(field -> field.arguments().isEmpty()).toList();
        recordDocumentation(spec, type.docs(), components);
        for (Names implemented : type.implemented()) {
            spec.addSuperinterface(ClassName.get(implemented.packageName(), implemented.simpleName()));
        }
        for (Names member : type.memberOf()) {
            spec.addSuperinterface(ClassName.get(member.packageName(), member.simpleName()));
        }
        addModelInterfaces(spec, options, schemaInterfaces(type));
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), groovy);
        for (Field field : components) {
            ParameterSpec.Builder component = ParameterSpec.builder(types.component(field), field.name());
            if (!field.sdlName().equals(field.name())) {
                component.addAnnotation(graphQlField(field.sdlName()));
            }
            directiveAnnotations(field.directives(), options).forEach(component::addAnnotation);
            if (field.docs().deprecation() != null && !DeprecatedAnnotationMapping.mapsTo(field.directives(), options,
                    DeprecatedAnnotationMapping.JAVA_ANNOTATION)) {
                component.addAnnotation(DEPRECATED);
            }
            spec.addRecordComponent(component.build());
        }
        return source(names.packageName(), spec);
    }

    static AnnotationSpec graphQlField(String sdlName) {
        return AnnotationSpec.builder(GRAPHQL_FIELD).addMember("value", "$S", sdlName).build();
    }

    /**
     * The parameter name of the {@code @Creator} constructor of a bean input for a field. The binding index lists the same names.
     *
     * @param fieldName the Java name of the input field
     * @return the name of the introspected property that the field makes
     */
    static String creatorParameter(String fieldName) {
        return BeanAccessors.propertyOfGetter(fieldName);
    }

    private static String getter(String name) {
        return "get" + BeanAccessors.suffix(name);
    }

    private static String setter(String name) {
        return "set" + BeanAccessors.suffix(name);
    }

    private String beanFile(ModelType type, Map<String, AbstractType> abstractsByName, Options options, boolean permitted) {
        Names names = type.names();
        boolean open = options.modelFinality() == ModelFinality.OPEN;
        TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC);
        if (!open) {
            spec.addModifiers(Modifier.FINAL);
        } else if (permitted) {
            spec.addModifiers(Modifier.NON_SEALED);
        }
        generated(spec, options);
        List<Field> properties = type.fields().stream().filter(field -> field.arguments().isEmpty()).toList();
        Set<String> direct = new HashSet<>();
        for (Field field : properties) {
            if (readsFieldDirectly(field, type.implemented(), abstractsByName, options)) {
                direct.add(field.name());
            }
        }
        boolean needsExactFieldNames = !direct.isEmpty();
        spec.addAnnotation(beanIntrospection(properties, direct, options));
        annotateModel(spec, type.directives(), options);
        if (!names.sdlName().equals(names.simpleName())) {
            spec.addAnnotation(AnnotationSpec.builder(GRAPHQL_TYPE).addMember("name", "$S", names.sdlName()).build());
        }
        documentation(spec, type.docs());
        for (Names implemented : type.implemented()) {
            spec.addSuperinterface(ClassName.get(implemented.packageName(), implemented.simpleName()));
        }
        for (Names member : type.memberOf()) {
            spec.addSuperinterface(ClassName.get(member.packageName(), member.simpleName()));
        }
        addModelInterfaces(spec, options, schemaInterfaces(type));
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), groovy);
        List<BeanProperty> beanProperties = new ArrayList<>(properties.size());
        for (Field field : properties) {
            beanProperties.add(new BeanProperty(field, types.component(field), false));
        }
        beanMembers(spec, ClassName.get(names.packageName(), names.simpleName()), beanProperties, direct,
                options.beanConstructor() == BeanConstructor.ALL_ARGS ? BeanConstructors.ALL_ARGS : BeanConstructors.NONE, options, open);
        return source(names.packageName(), spec);
    }

    /**
     * Adds the members of a bean to the type: the fields, the constructors, a getter and a setter for each property, and the value-based
     * {@code equals}, {@code hashCode} and {@code toString}. An object model and an input bean share them.
     */
    private static void beanMembers(TypeSpec.Builder spec, ClassName self, List<BeanProperty> properties, Set<String> direct,
                                    BeanConstructors constructors, Options options, boolean open) {
        for (BeanProperty bean : properties) {
            Field field = bean.field();
            FieldSpec.Builder property = FieldSpec.builder(bean.type(), field.name());
            boolean fieldAccess = direct.contains(field.name());
            if (!fieldAccess) {
                property.addModifiers(Modifier.PRIVATE);
            } else if (field.docs().deprecation() != null) {
                property.addAnnotation(DEPRECATED);
            }
            if (!field.sdlName().equals(field.name())) {
                property.addAnnotation(graphQlField(field.sdlName()));
            }
            spec.addField(property.build());
        }
        if (constructors != BeanConstructors.NONE && !properties.isEmpty()) {
            MethodSpec.Builder none = MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC);
            properties.stream().filter(BeanProperty::omission)
                    .forEach(bean -> none.addStatement("this.$N = $T.omitted()", bean.field().name(), ARGUMENT_VALUE));
            spec.addMethod(none.build());
            MethodSpec.Builder all = MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC);
            if (constructors == BeanConstructors.CREATOR) {
                all.addAnnotation(CREATOR);
            }
            for (BeanProperty bean : properties) {
                String name = bean.field().name();
                // the runtime hands an argument to the constructor only when it has the name of the introspected property
                String parameter = constructors == BeanConstructors.CREATOR ? creatorParameter(name) : name;
                all.addParameter(bean.type(), parameter);
                all.addStatement("this.$N = $N", name, parameter);
            }
            spec.addMethod(all.build());
        }
        for (BeanProperty bean : properties) {
            Field field = bean.field();
            MethodSpec.Builder getter = MethodSpec.methodBuilder(getter(field.name()))
                    .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
                    .returns(bean.type())
                    .addStatement("return this.$N", field.name());
            boolean mappedDeprecated = DeprecatedAnnotationMapping.mapsTo(field.directives(), options,
                    DeprecatedAnnotationMapping.JAVA_ANNOTATION);
            documentation(getter, field.docs(), mappedDeprecated);
            if (getterChangesPropertyName(field) && !direct.contains(field.name())) {
                getter.addAnnotation(graphQlField(field.sdlName()));
            }
            directiveAnnotations(field.directives(), options).forEach(getter::addAnnotation);
            spec.addMethod(getter.build());
            MethodSpec.Builder setter = MethodSpec.methodBuilder(setter(field.name()))
                    .addModifiers(Modifier.PUBLIC)
                    .addParameter(bean.type(), field.name())
                    .addStatement("this.$N = $N", field.name(), field.name());
            if (field.docs().deprecation() != null) {
                setter.addAnnotation(DEPRECATED);
            }
            spec.addMethod(setter.build());
        }
        MethodSpec.Builder equals = MethodSpec.methodBuilder("equals")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.BOOLEAN)
                .addParameter(new JavaTypes(options.nullableAnnotation()).nullableObject(), "other")
                .beginControlFlow("if (this == other)").addStatement("return true").endControlFlow()
                .beginControlFlow(open ? "if (other == null || getClass() != other.getClass())" : "if (!(other instanceof $T that))",
                        open ? new Object[0] : new Object[] {self})
                .addStatement("return false").endControlFlow();
        if (open) {
            equals.addStatement("$T that = ($T) other", self, self);
        }
        StringBuilder compared = new StringBuilder("return ");
        for (int i = 0; i < properties.size(); i++) {
            String name = properties.get(i).field().name();
            compared.append(i == 0 ? "" : " && ").append("$T.equals(this.").append(name).append(", that.").append(name).append(")");
        }
        if (properties.isEmpty()) {
            compared.append("true");
        }
        equals.addStatement(compared.toString(), properties.stream().map(f -> (Object) ClassName.get(java.util.Objects.class)).toArray());
        spec.addMethod(equals.build());
        StringBuilder hashed = new StringBuilder("return $T.hash(");
        StringBuilder printed = new StringBuilder("return $S");
        List<Object> printedArguments = new ArrayList<>();
        printedArguments.add(self.simpleName() + "{");
        for (int i = 0; i < properties.size(); i++) {
            String name = properties.get(i).field().name();
            hashed.append(i == 0 ? "" : ", ").append("this.").append(name);
            printed.append(" + $S + this.").append(name);
            printedArguments.add((i == 0 ? "" : ", ") + name + "=");
        }
        hashed.append(")");
        printed.append(" + $S");
        printedArguments.add("}");
        spec.addMethod(MethodSpec.methodBuilder("hashCode").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                .returns(TypeName.INT).addStatement(hashed.toString(), ClassName.get(java.util.Objects.class)).build());
        spec.addMethod(MethodSpec.methodBuilder("toString").addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                .returns(STRING).addStatement(printed.toString(), printedArguments.toArray()).build());
    }

    private static AnnotationSpec beanIntrospection(List<Field> properties, Set<String> direct, Options options) {
        AnnotationSpec.Builder introspected = AnnotationSpec.builder(INTROSPECTED);
        if (!direct.isEmpty()) {
            ClassName accessKind = INTROSPECTED.nestedClass("AccessKind");
            introspected.addMember("accessKind", "$T.METHOD", accessKind)
                    .addMember("accessKind", "$T.FIELD", accessKind);
            properties.forEach(field -> introspected.addMember("includes", "$S",
                    direct.contains(field.name()) ? field.name() : BeanAccessors.propertyOfGetter(field.name())));
        }
        return introspected.build();
    }

    /**
     * A field whose getter would rename the introspected property is read directly, so that the property keeps the SDL name. That is
     * only safe where no mapped annotation can apply to the field: a mapped annotation such as a security guard sits on the getter, and
     * field access would bypass it. So the field is read through its getter (named with {@code @GraphQLField}) when a directive on the
     * field itself, or on a field of the same name in any interface the type implements (transitively), maps to an annotation. The
     * getter then inherits the interface getter's annotations the way a lowercase field does.
     */
    private static boolean readsFieldDirectly(Field field, List<Names> implemented, Map<String, AbstractType> abstractsByName,
                                              Options options) {
        return getterChangesPropertyName(field) && !guarded(field, implemented, abstractsByName, options, new HashSet<>());
    }

    private static boolean guarded(Field field, List<Names> implemented, Map<String, AbstractType> abstractsByName, Options options,
                                   Set<String> visited) {
        if (!directiveAnnotations(field.directives(), options).isEmpty()) {
            return true;
        }
        for (Names names : implemented) {
            AbstractType declared = abstractsByName.get(qualified(names));
            if (declared == null || !visited.add(qualified(names))) {
                continue;
            }
            for (Field candidate : declared.fields()) {
                if (candidate.name().equals(field.name()) && guarded(candidate, List.of(), abstractsByName, options, visited)) {
                    return true;
                }
            }
            if (guarded(field, declared.implemented(), abstractsByName, options, visited)) {
                return true;
            }
        }
        return false;
    }

    private static boolean getterChangesPropertyName(Field field) {
        return !field.name().equals(BeanAccessors.propertyOfGetter(field.name()));
    }

    private String inputFile(InputType type, Options options) {
        Names names = type.names();
        if (groovy) {
            return source(names.packageName(), GroovyClasses.input(type, options));
        }
        if (options.inputStyle() == InputStyle.BEAN) {
            return inputBeanFile(type, options);
        }
        TypeSpec.Builder spec = TypeSpec.recordBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC);
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        List<Field> documented = new ArrayList<>(type.fields().size());
        for (InputField field : type.fields()) {
            documented.add(new Field(field.sdlName(), field.name(), field.type(), false, List.of(), field.docs(), field.directives(),
                    field.origin()));
        }
        recordDocumentation(spec, type.docs(), documented);
        addModelInterfaces(spec, options, List.of());
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), groovy);
        for (InputField field : type.fields()) {
            TypeName componentType = field.omission() ? omissionValue(types, field.type()) : types.component(field.type(), false);
            ParameterSpec.Builder component = ParameterSpec.builder(componentType, field.name());
            if (!field.sdlName().equals(field.name())) {
                component.addAnnotation(graphQlField(field.sdlName()));
            }
            directiveAnnotations(field.directives(), options).forEach(component::addAnnotation);
            if (field.docs().deprecation() != null && !DeprecatedAnnotationMapping.mapsTo(field.directives(), options,
                    DeprecatedAnnotationMapping.JAVA_ANNOTATION)) {
                component.addAnnotation(DEPRECATED);
            }
            spec.addRecordComponent(component.build());
        }
        return source(names.packageName(), spec);
    }

    private String inputBeanFile(InputType type, Options options) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
        generated(spec, options);
        spec.addAnnotation(INTROSPECTED);
        annotateModel(spec, type.directives(), options);
        documentation(spec, type.docs());
        addModelInterfaces(spec, options, List.of());
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), groovy);
        List<BeanProperty> properties = new ArrayList<>(type.fields().size());
        for (InputField field : type.fields()) {
            TypeName propertyType = field.omission() ? omissionValue(types, field.type()) : types.component(field.type(), false);
            properties.add(new BeanProperty(new Field(field.sdlName(), field.name(), field.type(), false, List.of(), field.docs(),
                    field.directives(), field.origin()), propertyType, field.omission()));
        }
        beanMembers(spec, ClassName.get(names.packageName(), names.simpleName()), properties, Set.of(), BeanConstructors.CREATOR, options, false);
        return source(names.packageName(), spec);
    }

    private String contractFile(ResolverContract contract, Options options) {
        Names names = contract.names();
        TypeSpec.Builder spec = TypeSpec.interfaceBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC);
        spec.addJavadoc("The resolver contract of $L.\n", names.sdlName().contains(".")
                ? "the field " + names.sdlName()
                : (contract.source() == null ? "the root type " : "the type ") + names.sdlName());
        generated(spec, options);
        options.contractAnnotations().forEach(text -> spec.addAnnotation(annotation(AnnotationTemplate.parse(text), options)));
        TypeName source = contract.source() == null ? null : JavaTypes.className(contract.source());
        spec.addSuperinterface(source == null ? JavaTypes.className(contract.marker())
                : ParameterizedTypeName.get(JavaTypes.className(contract.marker()), source));
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), groovy);
        boolean mapDeprecated = options.directiveAnnotations().containsKey(DEPRECATED_DIRECTIVE);
        for (ContractMethod method : contract.methods()) {
            boolean generic = method.wrapper().shape() == Wrapper.Shape.GENERIC;
            boolean subscription = contract.operation() == Operation.SUBSCRIPTION;
            boolean wrapped = generic || method.result() != ResultShape.NONE || method.optional();
            TypeName returned;
            if (generic) {
                returned = ParameterizedTypeName.get(JavaTypes.className(method.wrapper().className()),
                        subscription ? types.wrapped(method.returns()) : types.returned(method));
            } else {
                returned = wrapped ? types.returned(method) : types.component(method.returns(), false);
            }
            MethodSpec.Builder builder = MethodSpec.methodBuilder(method.name())
                    .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                    .returns(returned);
            boolean mappedDeprecated = DeprecatedAnnotationMapping.mapsTo(method.directives(), options,
                    DeprecatedAnnotationMapping.JAVA_ANNOTATION);
            documentation(builder, method.docs(), mappedDeprecated);
            if (ContractCoordinates.required(contract)) {
                builder.addAnnotation(AnnotationSpec.builder(SCHEMA_COORDINATE)
                        .addMember("value", "$S", method.coordinate().toString()).build());
            }
            directiveAnnotations(method.directives(), options).forEach(builder::addAnnotation);
            InjectedParameterNames injected = InjectedParameterNames.of(method, source != null);
            if (source != null) {
                builder.addParameter(source, injected.source());
            }
            for (Argument argument : method.arguments()) {
                ParameterSpec.Builder parameter = ParameterSpec.builder(types.component(argument.type(), false), argument.name());
                if (!argument.sdlName().equals(argument.name())) {
                    parameter.addAnnotation(AnnotationSpec.builder(GRAPHQL_ARGUMENT).addMember("value", "$S", argument.sdlName()).build());
                }
                if (mapDeprecated) {
                    deprecatedDirectiveAnnotations(argument.directives(), options).forEach(parameter::addAnnotation);
                }
                builder.addParameter(parameter.build());
            }
            for (DataLoaderParameter loader : method.dataLoaders()) {
                builder.addParameter(ParameterizedTypeName.get(DATA_LOADER, types.component(loader.key(), true),
                        types.component(loader.value(), true)), loader.name());
            }
            if (method.environment()) {
                builder.addParameter(ENVIRONMENT, injected.environment());
            }
            if (method.throwsException()) {
                builder.addException(ClassName.get(Exception.class));
            }
            spec.addMethod(builder.build());
        }
        return source(names.packageName(), spec);
    }

    /**
     * The interfaces that the schema implies for a model: the ones it implements, then the ones it is a member of.
     *
     * @param type the model
     * @return the interfaces, in that order
     */
    static List<Names> schemaInterfaces(ModelType type) {
        List<Names> implied = new ArrayList<>(type.implemented());
        implied.addAll(type.memberOf());
        return implied;
    }

    /**
     * Adds the interfaces of the option {@code modelInterfaces} after the ones that the schema implies. A name that the schema already
     * implies is added once, by the schema, so the model implements each interface once.
     *
     * @param spec    the model type
     * @param options the options
     * @param implied the interfaces that the schema implies for the model
     */
    static void addModelInterfaces(TypeSpec.Builder spec, Options options, List<Names> implied) {
        Set<String> added = new HashSet<>();
        implied.forEach(name -> added.add(name.qualifiedName()));
        options.modelInterfaces().stream().filter(added::add)
                .forEach(name -> spec.addSuperinterface(JavaTypes.className(name)));
    }

    static void annotateModel(TypeSpec.Builder spec, List<AppliedDirective> directives, Options options) {
        options.modelAnnotations().forEach(text -> spec.addAnnotation(annotation(AnnotationTemplate.parse(text), options)));
        directiveAnnotations(directives, options).forEach(spec::addAnnotation);
    }

    static List<AnnotationSpec> directiveAnnotations(List<AppliedDirective> directives, Options options) {
        List<AnnotationSpec> specs = new ArrayList<>();
        for (AppliedDirective directive : directives) {
            String text = options.directiveAnnotations().get(directive.name());
            if (text != null) {
                specs.add(annotation(AnnotationTemplate.parse(text).resolve(directive.arguments()), options));
            }
        }
        return specs;
    }

    static List<AnnotationSpec> deprecatedDirectiveAnnotations(List<AppliedDirective> directives, Options options) {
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
                specs.add(annotation(template.resolve(directive.arguments()), options));
            }
        }
        return specs == null ? List.of() : specs;
    }

    private static AnnotationSpec annotation(AnnotationTemplate template, Options options) {
        boolean groovy = options.language() == Language.GROOVY;
        AnnotationSpec.Builder builder = AnnotationSpec.builder(JavaTypes.className(template.getClassName()));
        template.getMembers().forEach(member -> builder.addMember(member.name(), "$L",
                groovy ? GroovyAnnotationValue.of(member.value()) : member.value()));
        return builder.build();
    }

    static TypeName omissionValue(JavaTypes types, TypeRef type) {
        TypeName value = type instanceof TypeRef.ListOf list
                ? ParameterizedTypeName.get(ClassName.get(List.class), types.reference(list.element()))
                : types.plain(type);
        return ParameterizedTypeName.get(ARGUMENT_VALUE, value);
    }

    static void recordDocumentation(TypeSpec.Builder spec, Docs docs, List<Field> components) {
        if (docs.description() != null) {
            spec.addJavadoc("$L\n", docs.description());
        }
        boolean separated = docs.description() == null;
        for (Field field : components) {
            String text = componentText(field.docs());
            if (text != null) {
                if (!separated) {
                    spec.addJavadoc("\n");
                    separated = true;
                }
                spec.addJavadoc("@param $L $L\n", field.name(), text);
            }
        }
        if (docs.deprecation() != null) {
            spec.addAnnotation(DEPRECATED);
            if (!separated) {
                spec.addJavadoc("\n");
            }
            spec.addJavadoc("@deprecated $L\n", docs.deprecation().reason());
        }
    }

    private static String componentText(Docs docs) {
        String reason = docs.deprecation() == null ? null : "Deprecated: " + docs.deprecation().reason();
        if (docs.description() == null) {
            return reason;
        }
        return reason == null ? docs.description() : docs.description() + "\n" + reason;
    }

    private String nameClassFile(NameClass nameClass, Options options) {
        TypeSpec.Builder spec = TypeSpec.classBuilder(nameClass.simpleName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
        generated(spec, options);
        for (NameConstant constant : nameClass.constants()) {
            spec.addField(FieldSpec.builder(STRING, constant.name(), Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
                    .initializer("$S", constant.value()).build());
        }
        spec.addMethod(MethodSpec.constructorBuilder().addModifiers(Modifier.PRIVATE).build());
        return source(nameClass.packageName(), spec);
    }

    static String write(String packageName, TypeSpec.Builder spec) {
        return write(packageName, spec, false, null);
    }

    static String write(String packageName, TypeSpec.Builder spec, boolean explicitJavaLangImports) {
        return write(packageName, spec, explicitJavaLangImports, null);
    }

    static String write(String packageName, TypeSpec.Builder spec, boolean explicitJavaLangImports, JavaLangCollisions collisions) {
        TypeSpec type = spec.build();
        JavaFile file = JavaFile.builder(packageName, type)
                .indent("    ")
                .skipJavaLangImports(!explicitJavaLangImports)
                .build();
        String source = file.toString();
        if (collisions != null) {
            // an explicit java.lang import wins over a same-package type, so the emitted reference is not shadowed
            collisions.noteGenerated(packageName, type.name);
        }
        if (collisions != null && !explicitJavaLangImports) {
            collisions.inspect(packageName, type.name, file, source);
        }
        return source;
    }

    static void generated(TypeSpec.Builder spec, Options options) {
        if (!options.generatedAnnotation().isEmpty()) {
            spec.addAnnotation(AnnotationSpec.builder(JavaTypes.className(options.generatedAnnotation()))
                    .addMember("value", "$S", GENERATOR).build());
        }
    }

    private static void documentation(MethodSpec.Builder builder, Docs docs, boolean mappedDeprecated) {
        if (docs.description() != null) {
            builder.addJavadoc("$L\n", docs.description());
        }
        if (docs.deprecation() != null) {
            if (!mappedDeprecated) {
                builder.addAnnotation(DEPRECATED);
            }
            if (docs.description() != null) {
                builder.addJavadoc("\n");
            }
            builder.addJavadoc("@deprecated $L\n", docs.deprecation().reason());
        }
    }

    static void documentation(TypeSpec.Builder builder, Docs docs) {
        documentation(builder, docs, false);
    }

    private static void documentation(TypeSpec.Builder builder, Docs docs, boolean mappedDeprecated) {
        if (docs.description() != null) {
            builder.addJavadoc("$L\n", docs.description());
        }
        if (docs.deprecation() != null) {
            if (!mappedDeprecated) {
                builder.addAnnotation(DEPRECATED);
            }
            builder.addJavadoc("@deprecated $L\n", docs.deprecation().reason());
        }
    }

    /**
     * A property of a generated bean.
     *
     * @param field the field that the property comes from
     * @param type  the type of the field, the getter and the setter
     * @param omission whether the type is an ArgumentValue, which the no-arg constructor starts as omitted
     */
    private record BeanProperty(Field field, TypeName type, boolean omission) {
    }

    /** The constructors that a bean has besides the implicit one. */
    private enum BeanConstructors {
        /** None. */
        NONE,
        /** A no-arg constructor and a constructor with every property. */
        ALL_ARGS,
        /** As {@code ALL_ARGS}, and the constructor with every property is the one that introspection selects. */
        CREATOR
    }
}

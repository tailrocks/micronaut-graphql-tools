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
import io.micronaut.graphql.tools.codegen.internal.GroovyProperties;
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
import io.micronaut.graphql.tools.codegen.ir.ResolverContract;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.ir.shared.Wrapper;
import io.micronaut.sourcegen.javapoet.AnnotationSpec;
import io.micronaut.sourcegen.javapoet.ClassName;
import io.micronaut.sourcegen.javapoet.CodeBlock;
import io.micronaut.sourcegen.javapoet.JavaFile;
import io.micronaut.sourcegen.javapoet.MethodSpec;
import io.micronaut.sourcegen.javapoet.ParameterizedTypeName;
import io.micronaut.sourcegen.javapoet.TypeName;
import io.micronaut.sourcegen.javapoet.TypeSpec;
import io.micronaut.sourcegen.javapoet.WildcardTypeName;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Emits one typed index alongside server code when the option is enabled. */
final class BindingIndexEmitter {

    private static final String CLASS_NAME = "GraphQLGeneratedBindingsIndex";
    private static final String PACKAGE = "io.micronaut.graphql.tools.generated";
    private static final ClassName JAVA_BINDINGS = ClassName.get(PACKAGE, "GraphQLGeneratedBindings");
    private static final ClassName JAVA_REGISTRAR = JAVA_BINDINGS.nestedClass("Registrar");
    private static final ClassName JAVA_RESOLVER_CALL = JAVA_BINDINGS.nestedClass("ResolverCall");
    private static final ClassName JAVA_PROPERTY_READER = JAVA_BINDINGS.nestedClass("PropertyReader");
    private static final ClassName JAVA_INPUT_CONSTRUCTOR = JAVA_BINDINGS.nestedClass("InputConstructor");
    private static final ParameterizedTypeName CLASS_ANY = ParameterizedTypeName.get(
            ClassName.get(Class.class), WildcardTypeName.subtypeOf(Object.class));
    private static final com.squareup.kotlinpoet.ClassName KOTLIN_BINDINGS =
            new com.squareup.kotlinpoet.ClassName(PACKAGE, "GraphQLGeneratedBindings");
    private static final com.squareup.kotlinpoet.ClassName KOTLIN_REGISTRAR = KOTLIN_BINDINGS.nestedClass("Registrar");
    private static final com.squareup.kotlinpoet.ClassName KOTLIN_RESOLVER_CALL = KOTLIN_BINDINGS.nestedClass("ResolverCall");
    private static final com.squareup.kotlinpoet.ClassName KOTLIN_PROPERTY_READER = KOTLIN_BINDINGS.nestedClass("PropertyReader");
    private static final com.squareup.kotlinpoet.ClassName KOTLIN_INPUT_CONSTRUCTOR = KOTLIN_BINDINGS.nestedClass("InputConstructor");
    private static final String GENERATOR = "io.micronaut.graphql.tools.codegen";

    private BindingIndexEmitter() {
    }

    static GeneratedFile emit(Ir ir, Options options, String schemaSha256) {
        return options.language() == Language.KOTLIN ? kotlin(ir, options, schemaSha256)
                : java(ir, options, schemaSha256, options.language() == Language.GROOVY);
    }

    private static GeneratedFile java(Ir ir, Options options, String schemaSha256, boolean groovy) {
        String packageName = options.effectiveResolverPackage();
        TypeSpec.Builder type = TypeSpec.classBuilder(CLASS_NAME).addModifiers(Modifier.PUBLIC, Modifier.FINAL)
                .addSuperinterface(JAVA_BINDINGS)
                .addAnnotation(ClassName.get("jakarta.inject", "Singleton"));
        if (groovy) {
            type.addAnnotation(ClassName.get("groovy.transform", "CompileStatic"));
        }
        if (!options.generatedAnnotation().isEmpty()) {
            type.addAnnotation(AnnotationSpec.builder(ClassName.bestGuess(options.generatedAnnotation()))
                    .addMember("value", "$S", GENERATOR).build());
        }
        type.addMethod(MethodSpec.methodBuilder("getSchemaSha256").addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC).returns(String.class).addStatement("return $S", schemaSha256).build());
        MethodSpec.Builder register = MethodSpec.methodBuilder("register").addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC).returns(void.class).addParameter(JAVA_REGISTRAR, "registrar");
        register.addAnnotation(AnnotationSpec.builder(ClassName.get(SuppressWarnings.class))
                .addMember("value", "$S", "unchecked").build());
        JavaTypes javaTypes = new JavaTypes(options.nullableAnnotation());
        for (ResolverContract contract : ir.contracts()) {
            for (ContractMethod method : contract.methods()) {
                if (method.wrapper().shape() == Wrapper.Shape.SUSPEND) {
                    continue;
                }
                String registration = contract.operation() == null ? "typeResolver" : "root";
                register.addStatement("registrar.$L($S, $T.class, $S, $L, $L, $S, $L)", registration,
                        method.coordinate().toString(), JavaTypes.className(contract.names()), method.name(),
                        javaParameterTypes(contract, method, groovy), javaParameterPlan(contract, method), method.origin().toString(),
                        javaResolverCall(contract, method, javaTypes));
            }
        }
        Map<String, AbstractType> abstracts = new HashMap<>();
        ir.abstractTypes().forEach(it -> abstracts.put(it.names().qualifiedName(), it));
        for (ModelType model : ir.models()) {
            for (Field field : model.fields()) {
                if (field.arguments().isEmpty()) {
                    addJavaProperty(register, model.names(), field, options, groovy && readAsProperty(field, model, abstracts, options)
                            ? field.name() : javaModelAccessor(field.name(), options, groovy));
                }
            }
        }
        for (AbstractType abstractType : ir.abstractTypes()) {
            for (Field field : abstractType.fields()) {
                if (field.arguments().isEmpty()) {
                    addJavaProperty(register, abstractType.names(), field, options,
                            javaModelAccessor(field.name(), options, groovy));
                }
            }
        }
        for (InputType input : ir.inputs()) {
            register.addStatement("registrar.input($S, $T.class, $L, $S, $L)", input.names().sdlName(),
                    JavaTypes.className(input.names()), javaInputOrder(input, options.inputStyle() == InputStyle.BEAN && !groovy),
                    input.origin().toString(),
                    javaInputConstructor(input, options, javaTypes));
        }
        for (EnumType enumeration : ir.enums()) {
            register.addStatement("registrar.enumValues($S, $T.class, $L, $S)", enumeration.names().sdlName(),
                    JavaTypes.className(enumeration.names()), javaEnumValues(enumeration), enumeration.origin().toString());
        }
        for (AbstractType abstractType : ir.abstractTypes()) {
            register.addStatement("registrar.typeResolver($S, $S, $T.class, $L, $S)", abstractType.names().sdlName(),
                    abstractTypeKind(abstractType),
                    JavaTypes.className(abstractType.names()),
                    javaAbstractMembers(abstractType), abstractType.origin().toString());
        }
        for (var scalar : ir.scalars()) {
            register.addStatement("registrar.scalar($S, $T.class, $S)", scalar.names().sdlName(),
                    JavaTypes.className(scalar.className()), scalar.origin().toString());
        }
        type.addMethod(register.build());
        String content = JavaFile.builder(packageName, type.build()).indent("    ").skipJavaLangImports(true).build().toString();
        if (groovy) {
            content = GroovyClasses.typeAnnotationsBeforeNames(content);
        }
        String extension = groovy ? ".groovy" : ".java";
        return new GeneratedFile(path(packageName, CLASS_NAME, extension), content);
    }

    private static void addJavaProperty(MethodSpec.Builder register, Names owner, Field field, Options options,
                                        String accessor) {
        ClassName ownerType = JavaTypes.className(owner);
        register.addStatement("registrar.property($S, $T.class, $S, true, $S, value -> value.$L)",
                owner.sdlName() + "." + field.sdlName(), ownerType, field.name(), field.origin().toString(), accessor);
    }

    // the static compiler of Groovy finds no getX() for a property such as Upper or aB that has no getter of its own in the source;
    // reading the property works. A field that is written under the name of its getter's property has that getter.
    private static boolean readAsProperty(Field field, ModelType model, Map<String, AbstractType> abstracts, Options options) {
        String name = field.name();
        if (!Character.isUpperCase(name.charAt(0)) && !BeanAccessors.groovyWritesOtherGetter(name)) {
            return false;
        }
        return name.equals(GroovyProperties.propertyName(name, field.directives(),
                BeanAccessors.interfaceDirectives(name, model.implemented(), abstracts), options, true,
                GroovyProperties.implementing(name, model.implemented(), abstracts)));
    }

    private static String javaModelAccessor(String name, Options options, boolean groovy) {
        if (groovy || options.modelStyle() == ModelStyle.BEAN) {
            return "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1) + "()";
        }
        return name + "()";
    }

    private static CodeBlock javaResolverCall(ResolverContract contract, ContractMethod method, JavaTypes types) {
        CodeBlock.Builder invocation = CodeBlock.builder().add("resolver.$L(", method.name());
        int slot = 0;
        boolean first = true;
        if (contract.source() != null) {
            invocation.add("($T) arguments.read(environment, $L)", JavaTypes.className(contract.source()), slot++);
            first = false;
        }
        for (Argument argument : method.arguments()) {
            invocation.add("$L($T) arguments.read(environment, $L)", first ? "" : ", ",
                    types.component(argument.type(), false).box(), slot++);
            first = false;
        }
        if (method.environment()) {
            invocation.add("$Lenvironment", first ? "" : ", ");
        }
        invocation.add(")");
        return CodeBlock.of("(resolver, environment, arguments) -> $L", invocation.build());
    }

    private static CodeBlock javaParameterPlan(ResolverContract contract, ContractMethod method) {
        List<String> slots = new ArrayList<>();
        if (contract.source() != null) {
            slots.add("SOURCE");
        }
        method.arguments().forEach(it -> slots.add("ARGUMENT:" + it.sdlName()));
        if (method.environment()) {
            slots.add("ENVIRONMENT");
        }
        CodeBlock.Builder values = CodeBlock.builder();
        for (int i = 0; i < slots.size(); i++) {
            values.add("$L$S", i == 0 ? "" : ", ", slots.get(i));
        }
        return CodeBlock.of("$T.of($L)", List.class, values.build());
    }

    private static CodeBlock javaParameterTypes(ResolverContract contract, ContractMethod method, boolean groovy) {
        // the static compiler of Groovy 4 finds no element type for List.of when a bare class literal stands beside a cast one
        CodeBlock cast = groovy ? CodeBlock.of("($T) ", CLASS_ANY) : CodeBlock.of("");
        CodeBlock.Builder values = CodeBlock.builder();
        JavaTypes types = new JavaTypes("");
        boolean first = true;
        if (contract.source() != null) {
            values.add("$L$T.class", cast, JavaTypes.className(contract.source()));
            first = false;
        }
        for (Argument argument : method.arguments()) {
            TypeName type = types.component(argument.type(), false);
            if (type instanceof ParameterizedTypeName parameterized) {
                type = parameterized.rawType;
            }
            values.add("$L($T) $T.class", first ? "" : ", ", CLASS_ANY, type);
            first = false;
        }
        if (method.environment()) {
            values.add("$L$L$T.class", first ? "" : ", ", cast, ClassName.get("graphql.schema", "DataFetchingEnvironment"));
        }
        return CodeBlock.of("$T.of($L)", List.class, values.build());
    }

    private static CodeBlock javaInputOrder(InputType input, boolean creatorNames) {
        CodeBlock.Builder values = CodeBlock.builder();
        for (int i = 0; i < input.fields().size(); i++) {
            String name = input.fields().get(i).name();
            values.add("$L$S", i == 0 ? "" : ", ", creatorNames ? JavaEmitter.creatorParameter(name) : name);
        }
        return CodeBlock.of("$T.of($L)", List.class, values.build());
    }

    private static CodeBlock javaInputConstructor(InputType input, Options options, JavaTypes types) {
        CodeBlock.Builder body = CodeBlock.builder().add("values -> new $T(", JavaTypes.className(input.names()));
        for (int i = 0; i < input.fields().size(); i++) {
            InputField field = input.fields().get(i);
            TypeName type = field.omission() ? JavaEmitter.omissionValue(types, field.type()) : types.component(field.type(), false);
            body.add("$L($T) values[$L]", i == 0 ? "" : ", ", type.box(), i);
        }
        return body.add(")").build();
    }

    private static CodeBlock javaEnumValues(EnumType enumeration) {
        CodeBlock.Builder entries = CodeBlock.builder();
        for (int i = 0; i < enumeration.values().size(); i++) {
            EnumValue value = enumeration.values().get(i);
            entries.add("$L$T.entry($S, $T.$L)", i == 0 ? "" : ", ", Map.class,
                    value.sdlName(), JavaTypes.className(enumeration.names()), value.name());
        }
        if (enumeration.values().isEmpty()) {
            return CodeBlock.of("$T.of()", Map.class);
        }
        return CodeBlock.of("$T.ofEntries($L)", Map.class, entries.build());
    }

    private static CodeBlock javaAbstractMembers(AbstractType abstractType) {
        CodeBlock.Builder entries = CodeBlock.builder();
        for (int i = 0; i < abstractType.members().size(); i++) {
            Names member = abstractType.members().get(i);
            entries.add("$L$T.entry($S, $T.class)", i == 0 ? "" : ", ", Map.class, member.sdlName(),
                    JavaTypes.className(member));
        }
        if (abstractType.members().isEmpty()) {
            return CodeBlock.of("$T.of()", Map.class);
        }
        return CodeBlock.of("$T.ofEntries($L)", Map.class, entries.build());
    }

    private static GeneratedFile kotlin(Ir ir, Options options, String schemaSha256) {
        String packageName = options.effectiveResolverPackage();
        com.squareup.kotlinpoet.ClassName generatedBindings = new com.squareup.kotlinpoet.ClassName(PACKAGE,
                "GraphQLGeneratedBindings");
        com.squareup.kotlinpoet.TypeSpec.Builder type = com.squareup.kotlinpoet.TypeSpec.classBuilder(CLASS_NAME)
                .addAnnotation(new com.squareup.kotlinpoet.ClassName("jakarta.inject", "Singleton"))
                .addSuperinterfaces(List.of(generatedBindings));
        if (!options.generatedAnnotation().isEmpty()) {
            type.addAnnotation(com.squareup.kotlinpoet.AnnotationSpec.builder(
                    com.squareup.kotlinpoet.ClassName.bestGuess(options.generatedAnnotation()))
                    .addMember("%S", GENERATOR).build());
        }
        type.addFunction(com.squareup.kotlinpoet.FunSpec.builder("getSchemaSha256")
                .addModifiers(com.squareup.kotlinpoet.KModifier.OVERRIDE)
                .returns(new com.squareup.kotlinpoet.ClassName("kotlin", "String"))
                .addStatement("return %S", schemaSha256).build());
        com.squareup.kotlinpoet.FunSpec.Builder register = com.squareup.kotlinpoet.FunSpec.builder("register")
                .addModifiers(com.squareup.kotlinpoet.KModifier.OVERRIDE)
                .addParameter("registrar", KOTLIN_REGISTRAR);
        KotlinTypes kotlinTypes = new KotlinTypes();
        for (ResolverContract contract : ir.contracts()) {
            for (ContractMethod method : contract.methods()) {
                if (method.wrapper().shape() == Wrapper.Shape.SUSPEND) {
                    continue;
                }
                String registration = contract.operation() == null ? "typeResolver" : "root";
                register.addStatement("registrar.%L(%S, %T::class.java, %S, %L, %L, %S, %L)", registration,
                        method.coordinate().toString(), KotlinTypes.className(contract.names().packageName(),
                                contract.names().simpleName()), method.name(), kotlinParameterTypes(contract, method),
                        kotlinParameterPlan(contract, method),
                        method.origin().toString(), kotlinResolverCall(contract, method, kotlinTypes));
            }
        }
        for (ModelType model : ir.models()) {
            for (Field field : model.fields()) {
                if (field.arguments().isEmpty()) {
                    addKotlinProperty(register, model.names(), field);
                }
            }
        }
        for (AbstractType abstractType : ir.abstractTypes()) {
            for (Field field : abstractType.fields()) {
                if (field.arguments().isEmpty()) {
                    addKotlinProperty(register, abstractType.names(), field);
                }
            }
        }
        for (InputType input : ir.inputs()) {
            register.addStatement("registrar.input(%S, %T::class.java, %L, %S, %L)", input.names().sdlName(),
                    KotlinTypes.className(input.names().packageName(), input.names().simpleName()), kotlinInputOrder(input),
                    input.origin().toString(), kotlinInputConstructor(input, kotlinTypes));
        }
        for (EnumType enumeration : ir.enums()) {
            register.addStatement("registrar.enumValues(%S, %T::class.java, %L, %S)", enumeration.names().sdlName(),
                    KotlinTypes.className(enumeration.names().packageName(), enumeration.names().simpleName()),
                    kotlinEnumValues(enumeration), enumeration.origin().toString());
        }
        for (AbstractType abstractType : ir.abstractTypes()) {
            register.addStatement("registrar.typeResolver(%S, %S, %T::class.java, %L, %S)", abstractType.names().sdlName(),
                    abstractTypeKind(abstractType),
                    KotlinTypes.className(abstractType.names().packageName(), abstractType.names().simpleName()),
                    kotlinAbstractMembers(abstractType), abstractType.origin().toString());
        }
        for (var scalar : ir.scalars()) {
            register.addStatement("registrar.scalar(%S, %T::class.javaObjectType, %S)", scalar.names().sdlName(),
                    KotlinTypes.of(scalar.className()), scalar.origin().toString());
        }
        type.addFunction(register.build());
        String content = com.squareup.kotlinpoet.FileSpec.builder(packageName, CLASS_NAME).addType(type.build())
                .indent("    ").build().toString();
        return new GeneratedFile(path(packageName, CLASS_NAME, ".kt"), content);
    }

    private static void addKotlinProperty(com.squareup.kotlinpoet.FunSpec.Builder register, Names owner, Field field) {
        com.squareup.kotlinpoet.ClassName ownerType = KotlinTypes.className(owner.packageName(), owner.simpleName());
        register.addStatement("registrar.property(%S, %T::class.java, %S, true, %S, %T { value -> value.%L })",
                owner.sdlName() + "." + field.sdlName(), ownerType, field.name(), field.origin().toString(),
                KOTLIN_PROPERTY_READER, field.name());
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinResolverCall(ResolverContract contract, ContractMethod method, KotlinTypes types) {
        com.squareup.kotlinpoet.CodeBlock.Builder invocation = com.squareup.kotlinpoet.CodeBlock.builder().add("resolver.%L(", method.name());
        int slot = 0;
        boolean first = true;
        if (contract.source() != null) {
            invocation.add("%Larguments.read(environment, %L) as %T", first ? "" : ", ", slot++,
                    KotlinTypes.of(contract.source()));
            first = false;
        }
        for (Argument argument : method.arguments()) {
            invocation.add("%Larguments.read(environment, %L) as %T", first ? "" : ", ", slot++,
                    types.component(argument.type()));
            first = false;
        }
        if (method.environment()) {
            invocation.add("%Lenvironment", first ? "" : ", ");
        }
        invocation.add(")");
        return com.squareup.kotlinpoet.CodeBlock.of("%T { resolver, environment, arguments -> %L }", KOTLIN_RESOLVER_CALL, invocation.build());
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinParameterPlan(ResolverContract contract, ContractMethod method) {
        List<String> slots = new ArrayList<>();
        if (contract.source() != null) {
            slots.add("SOURCE");
        }
        method.arguments().forEach(it -> slots.add("ARGUMENT:" + it.sdlName()));
        if (method.environment()) {
            slots.add("ENVIRONMENT");
        }
        com.squareup.kotlinpoet.CodeBlock.Builder values = com.squareup.kotlinpoet.CodeBlock.builder();
        for (int i = 0; i < slots.size(); i++) {
            values.add("%L%S", i == 0 ? "" : ", ", slots.get(i));
        }
        return com.squareup.kotlinpoet.CodeBlock.of("listOf(%L)", values.build());
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinParameterTypes(ResolverContract contract, ContractMethod method) {
        com.squareup.kotlinpoet.CodeBlock.Builder values = com.squareup.kotlinpoet.CodeBlock.builder();
        boolean first = true;
        if (contract.source() != null) {
            values.add("%T::class.java", KotlinTypes.of(contract.source()));
            first = false;
        }
        for (Argument argument : method.arguments()) {
            values.add("%L%L", first ? "" : ", ", kotlinParameterType(argument.type()));
            first = false;
        }
        if (method.environment()) {
            values.add("%L%T::class.java", first ? "" : ", ",
                    new com.squareup.kotlinpoet.ClassName("graphql.schema", "DataFetchingEnvironment"));
        }
        return com.squareup.kotlinpoet.CodeBlock.of("listOf(%L)", values.build());
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinParameterType(TypeRef type) {
        if (type instanceof TypeRef.ListOf) {
            return com.squareup.kotlinpoet.CodeBlock.of("%T::class.java", KotlinTypes.LIST);
        }
        if (type instanceof TypeRef.Builtin builtin) {
            return switch (builtin.scalar()) {
                case ID, STRING -> com.squareup.kotlinpoet.CodeBlock.of("%T::class.java", KotlinTypes.STRING);
                case INT -> kotlinPrimitiveParameter(KotlinTypes.INT, builtin.nullable());
                case FLOAT -> kotlinPrimitiveParameter(KotlinTypes.DOUBLE, builtin.nullable());
                case BOOLEAN -> kotlinPrimitiveParameter(KotlinTypes.BOOLEAN, builtin.nullable());
            };
        }
        if (type instanceof TypeRef.Mapped mapped) {
            com.squareup.kotlinpoet.ClassName kotlinType = KotlinTypes.of(mapped.className());
            if (kotlinPrimitive(kotlinType)) {
                return kotlinPrimitiveParameter(kotlinType, mapped.nullable());
            }
            return com.squareup.kotlinpoet.CodeBlock.of("%T::class.java", kotlinType);
        }
        TypeRef.Reference reference = (TypeRef.Reference) type;
        return com.squareup.kotlinpoet.CodeBlock.of("%T::class.java", KotlinTypes.className(
                reference.target().packageName(), reference.target().simpleName()));
    }

    private static boolean kotlinPrimitive(com.squareup.kotlinpoet.ClassName type) {
        return type.equals(KotlinTypes.INT) || type.equals(KotlinTypes.DOUBLE)
                || type.equals(KotlinTypes.BOOLEAN)
                || type.equals(new com.squareup.kotlinpoet.ClassName("kotlin", "Long"))
                || type.equals(new com.squareup.kotlinpoet.ClassName("kotlin", "Float"))
                || type.equals(new com.squareup.kotlinpoet.ClassName("kotlin", "Short"))
                || type.equals(new com.squareup.kotlinpoet.ClassName("kotlin", "Byte"))
                || type.equals(new com.squareup.kotlinpoet.ClassName("kotlin", "Char"));
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinPrimitiveParameter(com.squareup.kotlinpoet.ClassName type,
                                                                               boolean nullable) {
        if (nullable) {
            String wrapper = switch (type.getSimpleName()) {
                case "Int" -> "Integer";
                case "Double" -> "Double";
                case "Boolean" -> "Boolean";
                case "Long" -> "Long";
                case "Float" -> "Float";
                case "Short" -> "Short";
                case "Byte" -> "Byte";
                case "Char" -> "Character";
                default -> throw new IllegalArgumentException("Not a Kotlin primitive type: " + type);
            };
            return com.squareup.kotlinpoet.CodeBlock.of("%T::class.java",
                    new com.squareup.kotlinpoet.ClassName("java.lang", wrapper));
        }
        return com.squareup.kotlinpoet.CodeBlock.of("%T::class.javaPrimitiveType!!", type);
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinInputOrder(InputType input) {
        com.squareup.kotlinpoet.CodeBlock.Builder values = com.squareup.kotlinpoet.CodeBlock.builder();
        for (int i = 0; i < input.fields().size(); i++) {
            values.add("%L%S", i == 0 ? "" : ", ", input.fields().get(i).name());
        }
        return com.squareup.kotlinpoet.CodeBlock.of("listOf(%L)", values.build());
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinInputConstructor(InputType input, KotlinTypes types) {
        com.squareup.kotlinpoet.CodeBlock.Builder body = com.squareup.kotlinpoet.CodeBlock.builder().add("%T { values -> %T(", KOTLIN_INPUT_CONSTRUCTOR,
                KotlinTypes.className(input.names().packageName(), input.names().simpleName()));
        for (int i = 0; i < input.fields().size(); i++) {
            InputField field = input.fields().get(i);
            com.squareup.kotlinpoet.TypeName valueType = field.omission()
                    ? com.squareup.kotlinpoet.ParameterizedTypeName.get(new com.squareup.kotlinpoet.ClassName("io.micronaut.graphql.tools.input", "ArgumentValue"),
                    types.wrapped(field.type())) : types.component(field.type());
            body.add("%Lvalues[%L] as %T", i == 0 ? "" : ", ", i, valueType);
        }
        return body.add(") }").build();
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinEnumValues(EnumType enumeration) {
        com.squareup.kotlinpoet.CodeBlock.Builder values = com.squareup.kotlinpoet.CodeBlock.builder().add("mapOf(");
        for (int i = 0; i < enumeration.values().size(); i++) {
            EnumValue value = enumeration.values().get(i);
            values.add("%L%S to %T.%L", i == 0 ? "" : ", ", value.sdlName(),
                    KotlinTypes.className(enumeration.names().packageName(), enumeration.names().simpleName()), value.name());
        }
        return values.add(")").build();
    }

    private static com.squareup.kotlinpoet.CodeBlock kotlinAbstractMembers(AbstractType abstractType) {
        com.squareup.kotlinpoet.CodeBlock.Builder members = com.squareup.kotlinpoet.CodeBlock.builder().add("mapOf(");
        for (int i = 0; i < abstractType.members().size(); i++) {
            Names member = abstractType.members().get(i);
            members.add("%L%S to %T::class.java", i == 0 ? "" : ", ", member.sdlName(),
                    KotlinTypes.className(member.packageName(), member.simpleName()));
        }
        return members.add(")").build();
    }

    private static String path(String packageName, String simpleName, String extension) {
        return (packageName.isEmpty() ? "" : packageName.replace('.', '/') + "/") + simpleName + extension;
    }

    private static String abstractTypeKind(AbstractType abstractType) {
        return switch (abstractType.kind()) {
            case INTERFACE -> "interface";
            case UNION -> "union";
            case OBJECT -> "object-interface";
        };
    }
}

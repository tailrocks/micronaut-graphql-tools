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

import io.micronaut.sourcegen.javapoet.ClassName;
import io.micronaut.sourcegen.javapoet.CodeBlock;
import io.micronaut.sourcegen.javapoet.FieldSpec;
import io.micronaut.sourcegen.javapoet.MethodSpec;
import io.micronaut.sourcegen.javapoet.ParameterizedTypeName;
import io.micronaut.sourcegen.javapoet.TypeName;
import io.micronaut.sourcegen.javapoet.TypeSpec;

import javax.lang.model.element.Modifier;
import java.util.List;
import java.util.Objects;

/**
 * The builders of the style {@code APOLLO_LEGACY}: a nested {@code Builder} and a static {@code builder()} for each request class and
 * each input record. A position that may be left out is an {@code InputValue} that starts omitted; its plain setter takes the value
 * ({@code null} is an explicit null), its {@code ...Input} setter takes the {@code InputValue} and its {@code ...IfNotNull} setter takes the
 * value and changes nothing for {@code null}. A required position has the plain
 * setter only, and {@code build()} fails for one that was never set or was set to {@code null}.
 */
final class ClientBuilders {

    private static final ClassName INPUT_VALUE = ClassName.get("io.micronaut.graphql.tools.client", "InputValue");
    private static final String BUILDER = "Builder";

    private ClientBuilders() {
    }

    /**
     * Adds the {@code builder()} method and the nested {@code Builder} to a type.
     *
     * @param owner     the type that gets the builder
     * @param outer     the class of the owner
     * @param label     the name that a failure names before the field
     * @param slots     the positions, in the order of the canonical constructor
     * @param result    the class that {@code build()} returns
     * @param variables the record that the result wraps, or null when the result takes the positions itself
     */
    static void add(TypeSpec.Builder owner, ClassName outer, String label, List<Slot> slots, ClassName result,
                    ClassName variables) {
        ClassName builder = outer.nestedClass(BUILDER);
        owner.addMethod(MethodSpec.methodBuilder("builder").addModifiers(Modifier.PUBLIC, Modifier.STATIC).returns(builder)
                .addJavadoc("Returns a new builder, which leaves every position that may be left out omitted.\n")
                .addStatement("return new $T()", builder).build());
        TypeSpec.Builder spec = TypeSpec.classBuilder(BUILDER).addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
                .addJavadoc("The builder of {@link $T}: reusable and not thread-safe, and {@code build()} does not reset it.\n", outer);
        spec.addMethod(MethodSpec.constructorBuilder().addModifiers(Modifier.PRIVATE).build());
        CodeBlock.Builder arguments = CodeBlock.builder();
        MethodSpec.Builder build = MethodSpec.methodBuilder("build").addModifiers(Modifier.PUBLIC).returns(result)
                .addJavadoc("Builds the value.\n\n@return the value\n@throws IllegalStateException when a required position was not set, or was set to null\n");
        boolean first = true;
        for (Slot slot : slots) {
            String name = slot.name();
            if (slot.required()) {
                TypeName stored = slot.type().box();
                spec.addField(FieldSpec.builder(stored, name, Modifier.PRIVATE).build());
                spec.addMethod(setter(name, builder, slot.type(), "this.$N = $N", "Sets the value of the required position {@code " + name + "}.\n"));
                build.beginControlFlow("if ($N == null)", name)
                        .addStatement("throw new $T($S)", IllegalStateException.class,
                                "The required field " + label + "." + name + " is not set, or is null")
                        .endControlFlow();
            } else {
                TypeName state = ParameterizedTypeName.get(INPUT_VALUE, slot.wrapped());
                spec.addField(FieldSpec.builder(state, name, Modifier.PRIVATE).initializer("$T.omitted()", INPUT_VALUE).build());
                spec.addMethod(setter(name, builder, slot.type(), "this.$N = $T.ofNullable($N)",
                        "Sends the value of {@code " + name + "}; null sends an explicit null.\n", INPUT_VALUE));
                spec.addMethod(MethodSpec.methodBuilder(name + "Input").addModifiers(Modifier.PUBLIC).returns(builder)
                        .addJavadoc("Sets {@code $L} to a value, to an explicit null, or back to omitted.\n", name)
                        .addParameter(state, name)
                        .addStatement("this.$N = $T.requireNonNull($N, $S)", name, Objects.class, name, name)
                        .addStatement("return this").build());
                spec.addMethod(MethodSpec.methodBuilder(name + "IfNotNull").addModifiers(Modifier.PUBLIC).returns(builder)
                        .addJavadoc("Sends the value of {@code $L} when it is not null, and changes nothing when it is null.\n", name)
                        .addParameter(slot.type(), name)
                        .beginControlFlow("if ($N != null)", name)
                        .addStatement("this.$N = $T.of($N)", name, INPUT_VALUE, name)
                        .endControlFlow()
                        .addStatement("return this").build());
            }
            arguments.add(first ? "$N" : ", $N", name);
            first = false;
        }
        if (variables == null) {
            build.addStatement("return new $T($L)", result, arguments.build());
        } else {
            build.addStatement("return new $T(new $T($L))", result, variables, arguments.build());
        }
        spec.addMethod(build.build());
        owner.addType(spec.build());
    }

    private static MethodSpec setter(String name, ClassName builder, TypeName type, String assignment, String doc, Object... extra) {
        MethodSpec.Builder method = MethodSpec.methodBuilder(name).addModifiers(Modifier.PUBLIC).returns(builder)
                .addJavadoc(doc).addParameter(type, name);
        if (extra.length == 0) {
            method.addStatement(assignment, name, name);
        } else {
            method.addStatement(assignment, name, extra[0], name);
        }
        return method.addStatement("return this").build();
    }

    /**
     * A position of a record.
     *
     * @param name     the Java name, which is the name of the setter
     * @param type     the type that the plain setter takes: the value type of the position, without the {@code InputValue}, and nullable
     *                 when the position may be left out
     * @param wrapped  the type that the {@code InputValue} of the position wraps
     * @param required whether the position cannot be left out
     */
    record Slot(String name, TypeName type, TypeName wrapped, boolean required) {
    }
}

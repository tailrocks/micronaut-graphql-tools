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

import io.micronaut.graphql.tools.codegen.internal.GroovyProperties;
import io.micronaut.graphql.tools.codegen.internal.BeanAccessors;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.InputField;
import io.micronaut.graphql.tools.codegen.ir.InputType;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.Docs;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.sourcegen.javapoet.AnnotationSpec;
import io.micronaut.sourcegen.javapoet.ClassName;
import io.micronaut.sourcegen.javapoet.CodeBlock;
import io.micronaut.sourcegen.javapoet.FieldSpec;
import io.micronaut.sourcegen.javapoet.MethodSpec;
import io.micronaut.sourcegen.javapoet.TypeName;
import io.micronaut.sourcegen.javapoet.TypeSpec;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Groovy classes with properties that the Groovy emitter writes where Java has a record that the introspection cannot use.
 * Micronaut's Groovy introspection reads the components of a Groovy {@code record} but finds no constructor arguments for it, so
 * an input, which the library builds through the introspection, and a {@code BEAN} model are {@code @Canonical} classes with
 * properties. A property is a field with no modifier: Groovy writes the accessors and {@code @Canonical} the constructors, the
 * equality and the text form. {@code @Canonical} has no member: Micronaut's Groovy annotation reader fails on one.
 * The annotations that the directives map to, except the one of {@code @deprecated}, go on an explicit getter, not on the field: an annotation such as a security guard
 * targets methods, which Groovy does not copy from a property's field to its accessor, and Micronaut reads the getter's
 * annotations as those of the property. A property inherits the mapped annotations of the same-named fields of the interfaces that
 * its type implements, because the accessor that Groovy writes does not inherit them from the interface getter. A model field whose name is not the one that the
 * getter gives the introspected property ({@code Upper}, {@code X}, {@code aB}) is written under that name with {@code @GraphQLField},
 * so that the property the field binds to is the guarded one, never an unguarded twin.
 */
final class GroovyClasses {

    private static final ClassName CANONICAL = ClassName.get("groovy.transform", "Canonical");

    // a block comment or a string literal, else a qualifying name with the annotation that follows its dot
    private static final Pattern ANNOTATION_IN_NAME = Pattern.compile(
            "/\\*(?s:.*?)\\*/|\"(?:\\\\.|[^\"\\\\\n])*+\"|\\b((?:[\\w$]++\\.)++) (@(?:[\\w$]++\\.)*+[\\w$]++) ");

    private static final String DEPRECATED_DIRECTIVE = GroovyProperties.DEPRECATED_DIRECTIVE;

    private GroovyClasses() {
    }

    /**
     * JavaPoet writes the annotation of a type that it names with its outer class or its package inside that name
     * ({@code Kinds. @Nullable Cash}, {@code java.util. @Nullable List}), which Groovy does not parse; it stands in front of the
     * name here. Comments and string literals are left as they are.
     *
     * @param source the source of a Groovy file, as JavaPoet writes it
     * @return the source with every such annotation in front of the name
     */
    static String typeAnnotationsBeforeNames(String source) {
        return ANNOTATION_IN_NAME.matcher(source).replaceAll(match -> Matcher.quoteReplacement(
                match.group(1) == null ? match.group() : match.group(2) + " " + match.group(1)));
    }

    static TypeSpec.Builder model(ModelType type, Map<String, AbstractType> abstractsByName, Options options, boolean mutable) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
        JavaEmitter.generated(spec, options);
        spec.addAnnotation(JavaEmitter.INTROSPECTED);
        JavaEmitter.annotateModel(spec, type.directives(), options);
        if (!names.sdlName().equals(names.simpleName())) {
            spec.addAnnotation(AnnotationSpec.builder(JavaEmitter.GRAPHQL_TYPE).addMember("name", "$S", names.sdlName()).build());
        }
        spec.addAnnotation(CANONICAL);
        JavaEmitter.documentation(spec, type.docs());
        for (Names implemented : type.implemented()) {
            spec.addSuperinterface(ClassName.get(implemented.packageName(), implemented.simpleName()));
        }
        for (Names member : type.memberOf()) {
            spec.addSuperinterface(ClassName.get(member.packageName(), member.simpleName()));
        }
        JavaEmitter.addModelInterfaces(spec, options, JavaEmitter.schemaInterfaces(type));
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), true);
        for (Field field : type.fields()) {
            if (field.arguments().isEmpty()) {
                List<AppliedDirective> inherited = BeanAccessors.interfaceDirectives(field.name(), type.implemented(), abstractsByName);
                boolean implementing = GroovyProperties.implementing(field.name(), type.implemented(), abstractsByName);
                property(spec, field.name(), field.sdlName(), types.component(field), mutable, field.docs(), field.directives(), inherited, options,
                        true, implementing);
            }
        }
        return spec;
    }

    static TypeSpec.Builder input(InputType type, Options options) {
        Names names = type.names();
        TypeSpec.Builder spec = TypeSpec.classBuilder(names.simpleName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
        JavaEmitter.generated(spec, options);
        spec.addAnnotation(JavaEmitter.INTROSPECTED);
        JavaEmitter.annotateModel(spec, type.directives(), options);
        spec.addAnnotation(CANONICAL);
        JavaEmitter.documentation(spec, type.docs());
        JavaEmitter.addModelInterfaces(spec, options, List.of());
        JavaTypes types = new JavaTypes(options.nullableAnnotation(), true);
        for (InputField field : type.fields()) {
            TypeName propertyType = field.omission() ? JavaEmitter.omissionValue(types, field.type()) : types.component(field.type(), false);
            property(spec, field.name(), field.sdlName(), propertyType, true, field.docs(), field.directives(), List.of(), options, false, false);
        }
        return spec;
    }

    private static void property(TypeSpec.Builder spec, String name, String sdlName, TypeName type, boolean mutable, Docs docs,
                                 List<AppliedDirective> directives, List<AppliedDirective> inherited, Options options, boolean bindByName,
                                 boolean implementing) {
        List<AnnotationSpec> guards = guards(directives, inherited, options);
        List<AnnotationSpec> onField = new ArrayList<>();
        for (AppliedDirective directive : directives) {
            if (directive.name().equals(DEPRECATED_DIRECTIVE)) {
                JavaEmitter.directiveAnnotations(List.of(directive), options).stream()
                        .filter(annotation -> !onField.contains(annotation)).forEach(onField::add);
            }
        }
        // a guarded field carries the name of the property that its getter makes, with @GraphQLField for the schema name: a field of
        // another name would be a second, unguarded property. The same holds for a field that an interface declares and whose getter Groovy
        // would write differently (the interface declares getAB for aB, Groovy writes getaB): the getter is written out like a guarded one
        String propertyName = GroovyProperties.propertyName(name, directives, inherited, options, bindByName, implementing);
        FieldSpec.Builder property = mutable ? FieldSpec.builder(type, propertyName) : FieldSpec.builder(type, propertyName, Modifier.FINAL);
        if (docs.description() != null) {
            property.addJavadoc(CodeBlock.of("$L\n", docs.description()));
        }
        if (docs.deprecation() != null) {
            if (!DeprecatedAnnotationMapping.mapsTo(directives, options, DeprecatedAnnotationMapping.JAVA_ANNOTATION)) {
                property.addAnnotation(JavaEmitter.DEPRECATED);
            }
            if (docs.description() != null) {
                property.addJavadoc(CodeBlock.of("\n"));
            }
            property.addJavadoc(CodeBlock.of("@deprecated $L\n", docs.deprecation().reason()));
        }
        if (!sdlName.equals(propertyName)) {
            property.addAnnotation(JavaEmitter.graphQlField(sdlName));
        }
        onField.forEach(property::addAnnotation);
        spec.addField(property.build());
        if (!guards.isEmpty() || implementing) {
            MethodSpec.Builder getter = MethodSpec.methodBuilder("get" + BeanAccessors.suffix(name))
                    .addModifiers(Modifier.PUBLIC).returns(type).addStatement("return $L", propertyName);
            guards.forEach(getter::addAnnotation);
            spec.addMethod(getter.build());
        }
    }

    /**
     * The annotations that go on the explicit getter of a field: those of its own directives and of the inherited ones, except the
     * one of {@code @deprecated}, without repeats.
     *
     * @param directives the applied directives of the field
     * @param inherited  the directives of the same-named fields of the interfaces that the type implements
     * @param options    the options of the generation
     * @return the annotations
     */
    private static List<AnnotationSpec> guards(List<AppliedDirective> directives, List<AppliedDirective> inherited, Options options) {
        Set<String> written = new HashSet<>();
        List<AnnotationSpec> guards = new ArrayList<>();
        for (AppliedDirective directive : GroovyProperties.mapped(directives, inherited)) {
            if (directive.name().equals(GroovyProperties.DEPRECATED_DIRECTIVE)) {
                continue;
            }
            for (AnnotationSpec annotation : JavaEmitter.directiveAnnotations(List.of(directive), options)) {
                if (written.add(annotation.toString())) {
                    guards.add(annotation);
                }
            }
        }
        return guards;
    }
}

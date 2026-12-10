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
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    private static final String DEPRECATED_DIRECTIVE = "deprecated";

    private GroovyClasses() {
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
        JavaTypes types = new JavaTypes(options.nullableAnnotation());
        for (Field field : type.fields()) {
            if (field.arguments().isEmpty()) {
                List<AppliedDirective> inherited = interfaceDirectives(field.name(), type.implemented(), abstractsByName, new HashSet<>());
                property(spec, field.name(), field.sdlName(), types.component(field), mutable, field.docs(), field.directives(), inherited, options, true);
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
        JavaTypes types = new JavaTypes(options.nullableAnnotation());
        for (InputField field : type.fields()) {
            TypeName propertyType = field.omission() ? JavaEmitter.omissionValue(types, field.type()) : types.component(field.type(), false);
            property(spec, field.name(), field.sdlName(), propertyType, true, field.docs(), field.directives(), List.of(), options, false);
        }
        return spec;
    }

    private static void property(TypeSpec.Builder spec, String name, String sdlName, TypeName type, boolean mutable, Docs docs,
                                 List<AppliedDirective> directives, List<AppliedDirective> inherited, Options options, boolean bindByName) {
        List<AppliedDirective> mapped = new ArrayList<>(directives);
        inherited.stream().filter(directive -> !directive.name().equals(DEPRECATED_DIRECTIVE)).forEach(mapped::add);
        Set<String> written = new HashSet<>();
        List<AnnotationSpec> guards = new ArrayList<>();
        List<AnnotationSpec> onField = new ArrayList<>();
        for (AppliedDirective directive : mapped) {
            for (AnnotationSpec annotation : JavaEmitter.directiveAnnotations(List.of(directive), options)) {
                if (!written.add(annotation.toString())) {
                    continue;
                }
                if (directive.name().equals(DEPRECATED_DIRECTIVE)) {
                    onField.add(annotation);
                } else {
                    guards.add(annotation);
                }
            }
        }
        String accessor = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        String propertyName = bindByName && !guards.isEmpty() ? introspectedName(accessor) : name;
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
        if (!guards.isEmpty()) {
            MethodSpec.Builder getter = MethodSpec.methodBuilder("get" + accessor)
                    .addModifiers(Modifier.PUBLIC).returns(type).addStatement("return $L", propertyName);
            guards.forEach(getter::addAnnotation);
            spec.addMethod(getter.build());
        }
    }

    /**
     * The name of the introspected property that the getter {@code get<accessor>} makes: Micronaut names it from the getter, with the
     * rule of its Groovy reader (the first letter lower-cased, unless an acronym of capitals starts the name), and a field of another
     * name is a second property that the getter's annotations do not reach. A guarded field carries this name, with {@code @GraphQLField} for the schema name, so that the
     * one property that binds the field is the guarded one.
     *
     * @param accessor the name of the getter without {@code get}
     * @return the name of the property
     */
    static String introspectedName(String accessor) {
        if (accessor.length() > 1 && Character.isUpperCase(accessor.charAt(1))
                && (accessor.length() == 2 || !Character.isLowerCase(accessor.charAt(2)))) {
            return accessor;
        }
        return Character.toLowerCase(accessor.charAt(0)) + accessor.substring(1);
    }

    /**
     * The directives of the fields named {@code name} in the interfaces, transitively. Groovy writes a property as a field and its
     * accessors with its own AST transforms, which copy nothing from the interface getter, so the property carries the mapped
     * annotations of the interface fields itself.
     */
    private static List<AppliedDirective> interfaceDirectives(String name, List<Names> implemented,
                                                              Map<String, AbstractType> abstractsByName, Set<String> visited) {
        List<AppliedDirective> directives = new ArrayList<>();
        for (Names names : implemented) {
            String qualified = names.packageName() + "." + names.simpleName();
            AbstractType declared = abstractsByName.get(qualified);
            if (declared == null || !visited.add(qualified)) {
                continue;
            }
            for (Field candidate : declared.fields()) {
                if (candidate.name().equals(name)) {
                    directives.addAll(candidate.directives());
                }
            }
            directives.addAll(interfaceDirectives(name, declared.implemented(), abstractsByName, visited));
        }
        return directives;
    }
}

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

import io.micronaut.graphql.tools.codegen.ir.ContractMethod;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.ResultShape;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.sourcegen.javapoet.AnnotationSpec;
import io.micronaut.sourcegen.javapoet.ClassName;
import io.micronaut.sourcegen.javapoet.ParameterizedTypeName;
import io.micronaut.sourcegen.javapoet.TypeName;

import java.util.List;

/**
 * The Java type of an IR type reference. A non-null {@code Int}, {@code Float} or {@code Boolean} is a primitive in a direct value
 * position unless the field is boxed; everything else, every list element and every type argument included, is a reference type.
 * A nullable position carries the nullable annotation as a type annotation, and a list is always a {@code java.util.List} of its
 * element.
 */
final class JavaTypes {

    static final ClassName DATA_FETCHER_RESULT = ClassName.get("graphql.execution", "DataFetcherResult");

    private final AnnotationSpec nullable;

    private final boolean groovy;

    JavaTypes(String nullableAnnotation) {
        this(nullableAnnotation, false);
    }

    /**
     * Creates the types of a language. Groovy does not parse {@code Outer.@Nullable Inner}, so for it a nullable nested type carries the
     * annotation in front of the outermost type, {@code @Nullable Outer.Inner}.
     *
     * @param nullableAnnotation the class name of the nullable annotation, empty for none
     * @param groovy             whether the output is Groovy
     */
    JavaTypes(String nullableAnnotation, boolean groovy) {
        this.nullable = nullableAnnotation.isEmpty() ? null : AnnotationSpec.builder(className(nullableAnnotation)).build();
        this.groovy = groovy;
    }

    /**
     * The type of the parameter of {@code equals}, {@code Object} that may be {@code null} when a nullable annotation is configured.
     *
     * @return the type
     */
    TypeName nullableObject() {
        return nullable == null ? ClassName.get(Object.class) : ClassName.get(Object.class).annotated(nullable);
    }

    TypeName component(Field field) {
        if (field.result() == ResultShape.ELEMENTS) {
            TypeRef.ListOf list = (TypeRef.ListOf) field.type();
            TypeName value = ParameterizedTypeName.get(ClassName.get(java.util.List.class),
                    ParameterizedTypeName.get(DATA_FETCHER_RESULT, reference(list.element(), false)));
            return list.isNullable() && nullable != null ? value.annotated(nullable) : value;
        }
        if (field.result() == ResultShape.VALUE) {
            return ParameterizedTypeName.get(DATA_FETCHER_RESULT, reference(field.type()));
        }
        return component(field.type(), field.boxed());
    }

    /**
     * The type of a value in a direct position: a non-null {@code Int}, {@code Float} or {@code Boolean} is a primitive unless it is boxed.
     *
     * @param type  the type of the value
     * @param boxed whether a primitive is written as its wrapper class
     * @return the Java type
     */
    TypeName component(TypeRef type, boolean boxed) {
        if (type instanceof TypeRef.Builtin builtin && !builtin.nullable() && !boxed) {
            switch (builtin.scalar()) {
                case INT:
                    return TypeName.INT;
                case FLOAT:
                    return TypeName.DOUBLE;
                case BOOLEAN:
                    return TypeName.BOOLEAN;
                default:
                    break;
            }
        }
        return reference(type);
    }

    /**
     * The type that a contract method returns before the wrapper of the method: the nullable type of the field in an
     * {@code Optional} when the method asks for it, and the value, or each element of a list, in a {@code DataFetcherResult}.
     * A wrapper keeps the nullable annotation on the type it wraps, and an {@code Optional} replaces it.
     *
     * @param method the method
     * @return the Java type
     */
    TypeName returned(ContractMethod method) {
        TypeRef type = method.returns();
        TypeName value;
        if (method.result() == ResultShape.ELEMENTS) {
            TypeRef.ListOf list = (TypeRef.ListOf) type;
            value = ParameterizedTypeName.get(ClassName.get(java.util.List.class),
                    ParameterizedTypeName.get(DATA_FETCHER_RESULT, reference(list.element(), false)));
            if (type.isNullable() && !method.optional() && nullable != null) {
                value = value.annotated(nullable);
            }
        } else {
            value = method.optional() ? wrapped(type) : reference(type);
        }
        if (method.optional()) {
            value = ParameterizedTypeName.get(ClassName.get(java.util.Optional.class), value);
        }
        return method.result() == ResultShape.VALUE ? ParameterizedTypeName.get(DATA_FETCHER_RESULT, value) : value;
    }

    /**
     * The type that an {@code InputValue} wraps for a position that may be left out: the type of the value without a nullable annotation
     * on the outermost level, because the wrapper tells the states apart, and with the annotation on every list element that is nullable.
     *
     * @param type the type of the position
     * @return the type argument of the wrapper
     */
    TypeName wrapped(TypeRef type) {
        if (type instanceof TypeRef.ListOf list) {
            return ParameterizedTypeName.get(ClassName.get(java.util.List.class), reference(list.element(), false));
        }
        return erased(type);
    }

    /**
     * The type that a plain builder setter takes for a position that may be left out: the type that an {@code InputValue} wraps, marked
     * nullable at the outermost level, because {@code null} sends an explicit null.
     *
     * @param type the type of the position
     * @return the Java type
     */
    TypeName nullableValue(TypeRef type) {
        return reference(type, true);
    }

    /**
     * The type of a type argument that is not a position of the model: a reference type without the nullable annotation, at every level.
     *
     * @param type the type
     * @return the Java type
     */
    TypeName plain(TypeRef type) {
        if (type instanceof TypeRef.ListOf list) {
            return ParameterizedTypeName.get(ClassName.get(java.util.List.class), plain(list.element()));
        }
        return erased(type);
    }

    TypeName reference(TypeRef type) {
        return reference(type, false);
    }

    private TypeName reference(TypeRef type, boolean forceNullable) {
        TypeName name;
        if (type instanceof TypeRef.ListOf list) {
            name = ParameterizedTypeName.get(ClassName.get(java.util.List.class), reference(list.element(), false));
        } else {
            name = erased(type);
        }
        return (forceNullable || type.isNullable()) && nullable != null ? annotate(name) : name;
    }

    private TypeName annotate(TypeName name) {
        if (groovy && name instanceof ClassName className && className.enclosingClassName() != null) {
            List<String> names = className.simpleNames();
            ClassName outer = className.topLevelClassName().annotated(List.of(nullable));
            for (String nested : names.subList(1, names.size())) {
                outer = outer.nestedClass(nested);
            }
            return outer;
        }
        return name.annotated(nullable);
    }

    /**
     * The class of a generated type. A simple name with dots is a nested type: the names of its enclosing types, then its own.
     *
     * @param names the names of the type
     * @return the class
     */
    static ClassName className(Names names) {
        String[] path = names.simpleName().split("\\.");
        return ClassName.get(names.packageName(), path[0], java.util.Arrays.copyOfRange(path, 1, path.length));
    }

    /**
     * The class of a configured qualified name. JavaPoet infers nested types from uppercase name segments; when that inference fails
     * for a lowercase simple name, the final segment is the class name and the preceding segments are its package.
     *
     * @param qualifiedName the qualified name of the class
     * @return the class
     */
    static ClassName className(String qualifiedName) {
        try {
            return ClassName.bestGuess(qualifiedName);
        } catch (IllegalArgumentException exception) {
            int separator = qualifiedName.lastIndexOf('.');
            if (separator <= 0 || separator == qualifiedName.length() - 1) {
                throw exception;
            }
            return ClassName.get(qualifiedName.substring(0, separator), qualifiedName.substring(separator + 1));
        }
    }

    static String qualify(String packageName, String simpleName) {
        return packageName.isEmpty() ? simpleName : packageName + "." + simpleName;
    }

    private static TypeName erased(TypeRef type) {
        if (type instanceof TypeRef.Builtin builtin) {
            return switch (builtin.scalar()) {
                case ID, STRING -> ClassName.get(String.class);
                case INT -> ClassName.get(Integer.class);
                case FLOAT -> ClassName.get(Double.class);
                case BOOLEAN -> ClassName.get(Boolean.class);
            };
        } else if (type instanceof TypeRef.Mapped mapped) {
            return className(mapped.className());
        }
        TypeRef.Reference reference = (TypeRef.Reference) type;
        return className(reference.target());
    }
}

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
package io.micronaut.graphql.tools.mapping;

import graphql.language.FieldDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.SourceLocation;
import io.micronaut.core.annotation.Internal;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

import static io.micronaut.core.util.ArgumentUtils.requireNonNull;

/**
 * @author Alexey Zhokhov
 */
public final class TypeMappingContext implements MappingContext {

    private final ObjectTypeDefinition objectTypeDefinition;
    private final String fieldName;
    private final @Nullable String argumentName;

    private final @Nullable Class<?> mappedClass;
    private final @Nullable String mappedMethod;

    private TypeMappingContext(ObjectTypeDefinition objectTypeDefinition, String fieldName,
                               @Nullable String argumentName, @Nullable Class<?> mappedClass,
                               @Nullable String mappedMethod) {
        this.objectTypeDefinition = objectTypeDefinition;
        this.fieldName = fieldName;
        this.argumentName = argumentName;
        this.mappedClass = mappedClass;
        this.mappedMethod = mappedMethod;
    }

    /**
     * @param objectTypeDefinition the object type
     * @param fieldName            the field
     * @return the context of the field; for the library's own use
     */
    @Internal
    public static TypeMappingContext forField(ObjectTypeDefinition objectTypeDefinition, String fieldName) {
        requireNonNull("objectTypeDefinition", objectTypeDefinition);
        requireNonNull("fieldName", fieldName);

        return new TypeMappingContext(objectTypeDefinition, fieldName, null, null,
                null);
    }

    /**
     * @param mappingContext the context of the field
     * @param mappedClass    the Java class that serves it
     * @param mappedMethod   the Java method, or {@code null}
     * @return the context with the Java element; for the library's own use
     */
    @Internal
    public static TypeMappingContext forField(TypeMappingContext mappingContext, Class<?> mappedClass,
                                              @Nullable String mappedMethod) {
        requireNonNull("mappingContext", mappingContext);
        requireNonNull("mappedClass", mappedClass);

        return new TypeMappingContext(mappingContext.objectTypeDefinition, mappingContext.fieldName,
                null, mappedClass, mappedMethod);
    }

    /**
     * @param mappingContext the context of the field
     * @param argumentName   the argument
     * @return the context of the argument; for the library's own use
     */
    @Internal
    public static TypeMappingContext forArgument(TypeMappingContext mappingContext, String argumentName) {
        requireNonNull("mappingContext", mappingContext);
        requireNonNull("mappingContext.objectTypeDefinition", mappingContext.objectTypeDefinition);
        requireNonNull("mappingContext.fieldName", mappingContext.fieldName);
        requireNonNull("argumentName", argumentName);

        return new TypeMappingContext(
                mappingContext.objectTypeDefinition,
                mappingContext.fieldName,
                argumentName,
                mappingContext.getMappedClass(),
                mappingContext.getMappedMethod()
        );
    }

    public ObjectTypeDefinition getObjectTypeDefinition() {
        return objectTypeDefinition;
    }

    public FieldDefinition getFieldDefinition() {
        return objectTypeDefinition.getFieldDefinitions().stream()
                .filter(it -> it.getName().equals(fieldName))
                .findFirst()
                .get();
    }

    public Optional<InputValueDefinition> getInputValueDefinition() {
        if (argumentName == null) {
            return Optional.empty();
        }

        return getFieldDefinition().getInputValueDefinitions().stream()
                .filter(it -> it.getName().equals(argumentName))
                .findFirst();
    }

    public String getGraphQlObjectType() {
        return objectTypeDefinition.getName();
    }

    public String getGraphQlField() {
        return fieldName;
    }

    public @Nullable String getGraphQlArgument() {
        return argumentName;
    }

    @Override
    public @Nullable Class<?> getMappedClass() {
        return mappedClass;
    }

    public @Nullable String getMappedMethod() {
        return mappedMethod;
    }

    @Override
    public String getCoordinate() {
        String coordinate = getGraphQlObjectType() + "." + fieldName;
        return argumentName != null ? coordinate + "(" + argumentName + ":)" : coordinate;
    }

    @Override
    public @Nullable SourceLocation getSourceLocation() {
        if (argumentName != null) {
            return getInputValueDefinition().map(InputValueDefinition::getSourceLocation).orElse(null);
        }
        return getFieldDefinition().getSourceLocation();
    }

    @Override
    public String getMessage(String superMessage) {
        StringBuilder builder = new StringBuilder(superMessage);

        builder.append("\n  GraphQL coordinate: ").append(MappingContext.describeCoordinate(getCoordinate(),
                getSourceLocation()));

        if (argumentName != null) {
            builder.append("\n  GraphQL argument: ").append(argumentName);
        }

        if (mappedClass != null) {
            builder.append("\n  Mapped class: ").append(mappedClass.getName());
        }
        if (mappedMethod != null) {
            builder.append("\n  Mapped method: ").append(mappedMethod);
        }

        return builder.toString();
    }

}

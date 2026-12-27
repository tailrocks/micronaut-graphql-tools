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

import graphql.language.InputObjectTypeDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.SourceLocation;
import org.jspecify.annotations.Nullable;

import static io.micronaut.core.util.ArgumentUtils.requireNonNull;

/**
 * @author Alexey Zhokhov
 */
public final class InputMappingContext implements MappingContext {

    private final InputObjectTypeDefinition inputObjectTypeDefinition;
    private final String inputValueName;

    private final Class<?> mappedClass;
    private final @Nullable String mappedProperty;

    public InputMappingContext(InputObjectTypeDefinition inputObjectTypeDefinition,
                               String inputValueName,
                               Class<?> mappedClass,
                               @Nullable String mappedProperty) {
        requireNonNull("inputObjectTypeDefinition", inputObjectTypeDefinition);
        requireNonNull("inputValueName", inputValueName);
        requireNonNull("mappedClass", mappedClass);

        this.inputObjectTypeDefinition = inputObjectTypeDefinition;
        this.inputValueName = inputValueName;
        this.mappedClass = mappedClass;
        this.mappedProperty = mappedProperty;
    }

    @Override
    public Class<?> getMappedClass() {
        return mappedClass;
    }

    public @Nullable String getMappedProperty() {
        return mappedProperty;
    }

    @Override
    public String getCoordinate() {
        return getGraphQlInputObjectType() + "." + inputValueName;
    }

    @Override
    public @Nullable SourceLocation getSourceLocation() {
        return getInputValueDefinition().getSourceLocation();
    }

    @Override
    public String getMessage(String superMessage) {
        StringBuilder builder = new StringBuilder(superMessage);

        builder.append("\n  GraphQL coordinate: ").append(MappingContext.describeCoordinate(getCoordinate(),
                getSourceLocation()));

        if (mappedClass != null) {
            builder.append("\n  Mapped class: ").append(mappedClass.getName());
        }

        if (mappedProperty != null) {
            builder.append("\n  Mapped property: ").append(mappedProperty);
        }

        return builder.toString();
    }

    public InputObjectTypeDefinition getInputObjectTypeDefinition() {
        return inputObjectTypeDefinition;
    }

    public InputValueDefinition getInputValueDefinition() {
        return inputObjectTypeDefinition.getInputValueDefinitions().stream()
                .filter(it -> it.getName().equals(inputValueName))
                .findFirst()
                .get();
    }

    public String getGraphQlInputObjectType() {
        return inputObjectTypeDefinition.getName();
    }

    public String getGraphQlInputValue() {
        return inputValueName;
    }

}

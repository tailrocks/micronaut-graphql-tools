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

/**
 * When a contract method carries {@code @GraphQLSchemaCoordinate}: only when identifier mappings name it differently from its
 * field, where binding by name cannot find the field. Every other method keeps binding by name.
 */
final class ContractCoordinates {

    private ContractCoordinates() {
    }

    static boolean required(ContractMethod method) {
        return !method.name().equals(method.coordinate().fieldName());
    }
}

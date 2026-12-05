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
import io.micronaut.graphql.tools.codegen.ir.Ir;
import io.micronaut.graphql.tools.codegen.ir.ResolverContract;

/**
 * When the contract methods carry {@code @GraphQLSchemaCoordinate}. A class that has one method with a coordinate binds only
 * the methods that have one, so as soon as any contract method is named differently from its field (identifier mappings), every
 * contract method declares its coordinate, and a bean that implements several contracts binds all of their methods.
 */
final class ContractCoordinates {

    private ContractCoordinates() {
    }

    static boolean required(Ir ir) {
        for (ResolverContract contract : ir.contracts()) {
            for (ContractMethod method : contract.methods()) {
                if (!method.name().equals(method.coordinate().fieldName())) {
                    return true;
                }
            }
        }
        return false;
    }
}

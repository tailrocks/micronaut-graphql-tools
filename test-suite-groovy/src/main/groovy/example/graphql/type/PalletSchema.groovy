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
package example.graphql.type

import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer
import jakarta.inject.Singleton

// The schema of the rename fixtures (Pallet, Pace, PalletQuery) lives beside the shared schema, not in it: the three test suites serve
// one schema.graphqls, and these fixtures exist in this suite only (the native smoke test and GraphQLSmokeSpec run with the
// environment). src/main/resources/rename/rename.graphqls is the same SDL, which the compile-time checks read with the schema of the
// application.
@CompileStatic
@Singleton
@Requires(env = PalletSchema.RENAME)
class PalletSchema implements GraphQLTypeDefinitionRegistryCustomizer {

    static final String RENAME = 'rename'

    @Override
    void customize(TypeDefinitionRegistry registry) {
        registry.merge(new SchemaParser().parse(
                'type Pallet { id: ID! class: String! headline: String! pace: Pace! }\n' +
                        'enum Pace { SLOW class default }\n' +
                        'extend type Query { pallet: Pallet! }\n' +
                        'extend type Mutation { repack(headline: String!, pace: Pace!): Pallet! }\n'))
    }
}

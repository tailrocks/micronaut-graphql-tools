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
package io.micronaut.graphql.tools.mapping.scalar

import graphql.scalars.ExtendedScalars
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping

/** Direct mapping contracts, unit rows with no startup. The negative diagnostic row moved to startup/broken-unrelated-scalar-bean (#807). */
class GraphQLScalarMappingSpec extends AbstractSpec {

    void "a mapping must declare output or input classes"() {
        when:
        GraphQLScalarMapping.builder(ExtendedScalars.Json).build()

        then:
        def e = thrown(IllegalArgumentException)
        e.message == 'The mapping of the scalar JSON declares neither output nor input classes.'
    }

    void "primitives match their wrapper classes"() {
        given:
        def mapping = GraphQLScalarMapping.of(ExtendedScalars.GraphQLLong, Long)

        expect:
        mapping.isOutputClass(long)
        mapping.isInputClass(long)
        mapping.isOutputClass(Long)
        !mapping.isInputClass(Number)
        !mapping.isOutputClass(Number)
    }

}

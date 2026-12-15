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
package io.micronaut.graphql.tools.binding

import graphql.Scalars
import graphql.language.TypeName
import io.micronaut.graphql.tools.binding.internal.schema.ScalarCatalog
import spock.lang.Specification
import spock.lang.Unroll

// #1632: an ID field may return a Long, an Integer or a UUID, because graphql-java's ID scalar writes any value with
// String.valueOf. The spec runs on every graphql-java leg, so the coercion that the catalog relies on is checked on each.
class ScalarCatalogIdSpec extends Specification {

    static final UUID UUID_VALUE = UUID.fromString('123e4567-e89b-12d3-a456-426614174000')

    @Unroll
    def 'the ID scalar of graphql-java serializes #value as #text'() {
        expect:
        Scalars.GraphQLID.coercing.serialize(value) == text

        where:
        value      | text
        42L        | '42'
        7          | '7'
        UUID_VALUE | '123e4567-e89b-12d3-a456-426614174000'
    }

    @Unroll
    def 'an ID field may return #type'() {
        expect:
        ScalarCatalog.acceptsReturnClass('ID', type)

        where:
        type << [String, long, Long, int, Integer, UUID]
    }

    @Unroll
    def 'an ID field may not return #type'() {
        expect:
        !ScalarCatalog.acceptsReturnClass('ID', type)

        where:
        type << [Double, double, Short, BigInteger, Object]
    }

    def 'an ID argument or input field is still a String only'() {
        expect:
        ScalarCatalog.getSupportedClasses(new TypeName('ID')) == [String] as Set
        ScalarCatalog.getSupportedOutputClasses(new TypeName('ID')) == [String, long, Long, int, Integer, UUID] as Set
    }

    def 'no other scalar takes more classes in a field than in an argument'() {
        expect:
        ['String', 'Boolean', 'Int', 'Float', 'Long', 'Short', 'BigDecimal', 'BigInteger'].every {
            ScalarCatalog.getSupportedOutputClasses(new TypeName(it)) == ScalarCatalog.getSupportedClasses(new TypeName(it))
        }
    }

    def 'the client reads an ID into a String only'() {
        expect:
        ScalarCatalog.acceptsReadClassName('ID', 'java.lang.String')
        !ScalarCatalog.acceptsReadClassName('ID', 'java.lang.Long')
        !ScalarCatalog.acceptsClassName('ID', 'java.util.UUID')
    }

}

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
package io.micronaut.graphql.tools.mapping.resolver.root

import jakarta.inject.Singleton
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import org.intellij.lang.annotations.Language

class RootResolverScalarsStandardAsListFieldsSpec extends AbstractSpec {

    static final String SPEC_NAME = "RootResolverScalarsStandardAsListFieldsSpec"

    @Language("GraphQL")
    static final String SCHEMA1 = """
schema {
  query: Query
}

type Query {
  testString: [String]
  testBoolean: [Boolean]
  testInt: [Int]
  testFloat: [Float]
  testID: [ID]
}
"""

    @Language("GraphQL")
    static final String SCHEMA2 = """
schema {
  query: Query
}

type Query {
  testString: [String]!
  testBoolean: [Boolean]!
  testInt: [Int]!
  testFloat: [Float]!
  testID: [ID]!
}
"""

    @Language("GraphQL")
    static final String SCHEMA3 = """
schema {
  query: Query
}

type Query {
  testString: [String!]
  testBoolean: [Boolean!]
  testInt: [Int!]
  testFloat: [Float!]
  testID: [ID!]
}
"""

    @Language("GraphQL")
    static final String SCHEMA4 = """
schema {
  query: Query
}

type Query {
  testString: [String!]!
  testBoolean: [Boolean!]!
  testInt: [Int!]!
  testFloat: [Float!]!
  testID: [ID!]!
}
"""

    void "use standard graphql scalars as List method return types"() {
        given:
        startContext(schema, SPEC_NAME)

        when:
        def result = executeQuery("""
{
    testString
    testBoolean
    testInt
    testFloat
    testID
}
""")

        then:
        result.errors.isEmpty()
        result.data.testString == ['test1', 'test2']
        result.data.testBoolean == [false, true]
        result.data.testInt == [Integer.MIN_VALUE, Integer.MAX_VALUE]
        result.data.testFloat == [Float.MIN_VALUE as Double, Float.MAX_VALUE as Double]
        result.data.testID == ['id1', 'id2']

        where:
        schema << [SCHEMA1, SCHEMA2, SCHEMA3, SCHEMA4]
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        List<String> testString() {
            return ["test1", "test2"]
        }

        List<Boolean> testBoolean() {
            return [Boolean.FALSE, Boolean.TRUE]
        }

        List<Integer> testInt() {
            return [Integer.MIN_VALUE, Integer.MAX_VALUE]
        }

        List<Float> testFloat() {
            return [Float.MIN_VALUE, Float.MAX_VALUE]
        }

        List<String> testID() {
            return ["id1", "id2"]
        }
    }

}

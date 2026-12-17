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
package io.micronaut.graphql.tools.mapping.typeclass

import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException

// The contract of an object type that hand-written classes implement, where the declared Java type is not sealed: an introspected
// interface that is assignable to the declared type and declares the name with @GraphQLType(name). The order of the lookup is the
// dictionary, the concrete classes, the sealed hierarchy, then this contract.
class DeclaredContractSpec extends AbstractSpec {

    static final String SPEC_NAME = "DeclaredContractSpec"

    static String schema(String interfaceName, String objectType, String extraField = '') {
        """
schema {
  query: Query
}

type Query {
  results: [$interfaceName!]!
}

interface $interfaceName {
  title: String!
}

type $objectType implements $interfaceName {
  title: String!
$extraField}
"""
    }

    private SchemaBindingException startupFailure(String scenario, String schema) {
        startContext(schema, SPEC_NAME, ['spec.scenario': scenario])
        try {
            getGraphQLBean()
        } catch (BeanInstantiationException e) {
            return e.cause as SchemaBindingException
        }
        throw new AssertionError('the startup did not fail')
    }

    void "an interface that declares the name of the object type stands for it, without a dictionary entry"() {
        given:
        startContext(schema('Node', 'ContractAlpha'), SPEC_NAME, ['spec.scenario': 'contract-alpha'])

        when:
        def result = executeQuery("{ results { __typename title } }")

        then:
        result.errors.isEmpty()
        result.data.results*.__typename == ['ContractAlpha']
        result.data.results*.title == ['alpha']
    }

    void "a concrete class that declares the name wins over an interface that declares it too"() {
        given:
        startContext(schema('BetaNode', 'ContractBeta', '  extra: String\n'), SPEC_NAME, ['spec.scenario': 'contract-beta'])

        when:
        def result = executeQuery("{ results { __typename title ... on ContractBeta { extra } } }")

        then:
        result.errors.isEmpty()
        result.data.results*.extra == ['only on the class']
    }

    void "two assignable interfaces that declare one name are ambiguous"() {
        when:
        def failure = startupFailure('contract-gamma', schema('GammaNode', 'ContractGamma'))

        then:
        failure.getCode() == BindingCode.AMBIGUOUS_TYPE_CLASS
        failure.message.contains('ContractGamma')
        failure.message.contains(DeclaredContractTypes.GammaOne.name)
        failure.message.contains(DeclaredContractTypes.GammaTwo.name)
    }

    void "an interface that is not assignable to the declared type is ignored"() {
        when:
        def failure = startupFailure('contract-delta', schema('DeltaNode', 'ContractDelta'))

        then:
        failure.getCode() == BindingCode.INTERFACE_TYPE_MAPPING_NOT_PROVIDED
        failure.message.contains('ContractDelta')
    }

    void "an interface that declares no name does not match by its simple name"() {
        when:
        def failure = startupFailure('contract-epsilon', schema('EpsilonNode', 'ContractEpsilon'))

        then:
        failure.getCode() == BindingCode.INTERFACE_TYPE_MAPPING_NOT_PROVIDED
        failure.message.contains('ContractEpsilon')
    }

    void "a dictionary entry wins over an interface that declares the name"() {
        given:
        startContext(schema('ZetaNode', 'ContractZeta'), SPEC_NAME, ['spec.scenario': 'contract-zeta'])

        when:
        def result = executeQuery("{ results { __typename title } }")

        then:
        result.errors.isEmpty()
        result.data.results*.title == ['explicit']
    }
}

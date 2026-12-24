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
package io.micronaut.graphql.tools.execution

import graphql.ExecutionResult
import graphql.GraphqlErrorException
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimpleInstrumentationContext
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

/** A request that graphql-java ends with a GraphQL error thrown as an exception is answered with a result that has that error. */
class RequestErrorResultSpec extends AbstractSpec {

    static final String SPEC_NAME = 'RequestErrorResultSpec'

    void "a GraphQL error that ends the execution is a result with that error and without data"() {
        given:
        startContext(HELLO_SCHEMA, SPEC_NAME)

        when:
        ExecutionResult result = invoke('query Refused { hello }')

        then:
        result.errors*.message == ['refused by a rule']
        !result.isDataPresent()
        !result.toSpecification().containsKey('data')
    }

    void "another exception still fails the invocation"() {
        given:
        startContext(HELLO_SCHEMA, SPEC_NAME)

        when:
        invoke('query Broken { hello }')

        then:
        def e = thrown(Exception)
        generateMessage(e).contains('broken instrumentation')
    }

    private static String generateMessage(Throwable e) {
        StringBuilder text = new StringBuilder()
        for (Throwable t = e; t != null; t = t.cause) {
            text.append(t.message).append(' ')
        }
        text.toString()
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RequestErrorResultSpec')
    static class Refusing extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                      InstrumentationState state) {
            String name = parameters.executionContext.operationDefinition.name
            if (name == 'Refused') {
                throw GraphqlErrorException.newErrorException().message('refused by a rule').build()
            }
            if (name == 'Broken') {
                throw new IllegalStateException('broken instrumentation')
            }
            SimpleInstrumentationContext.noOp()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RequestErrorResultSpec')
    @GraphQLRootResolver
    static class Query {
        String hello() {
            'world'
        }
    }
}

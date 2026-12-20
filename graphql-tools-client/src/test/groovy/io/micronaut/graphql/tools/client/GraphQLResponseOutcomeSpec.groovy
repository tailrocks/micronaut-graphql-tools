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
package io.micronaut.graphql.tools.client

import io.micronaut.graphql.tools.client.GraphQLResponse.Outcome
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import spock.lang.Specification

import java.beans.Introspector

/**
 * {@link GraphQLResponse#outcome()} is a view of the fields that {@code isPartial()}, {@code hasErrors()} and {@code requireData()} read, so
 * it agrees with them for every combination of those fields.
 */
class GraphQLResponseOutcomeSpec extends Specification {

    private static final GraphQLError BOOM = GraphQLError.of('boom')

    private static GraphQLResponse<String> response(String data, boolean hasData, List<GraphQLError> errors) {
        new GraphQLResponse<String>(data, hasData, errors, null, null)
    }

    void "the outcome agrees with isPartial, hasErrors and requireData for data #data, hasData #hasData and errors #errors"() {
        given:
        def response = response(data, hasData, errors)
        def outcome = response.outcome()

        expect: 'the kind follows the data and the errors'
        outcome.class == kind

        and: 'Partial is exactly isPartial'
        (outcome instanceof Outcome.Partial) == response.partial

        and: 'only a response with data and no errors is a success'
        (outcome instanceof Outcome.Success) == (data != null && !response.hasErrors())

        and: 'a failure is exactly a response where requireData throws'
        (outcome instanceof Outcome.Failure) == throwsOnRequireData(response)

        and: 'the data of a success and of a partial result is the data that requireData returns'
        outcome instanceof Outcome.Failure || outcome.data() == response.requireData()

        and: 'the errors of a partial result and of a failure are the errors of the response'
        outcome instanceof Outcome.Success || outcome.errors() == response.errors()

        where:
        [data, hasData, errors] << [[null, 'x'], [false, true], [null, [], [BOOM], [BOOM, GraphQLError.of('again')]]].combinations()
        kind = data == null ? Outcome.Failure : (errors ? Outcome.Partial : Outcome.Success)
    }

    private static boolean throwsOnRequireData(GraphQLResponse<?> response) {
        try {
            response.requireData()
            false
        } catch (GraphQLErrorsException | GraphQLClientException ignored) {
            true
        }
    }

    void "a response with data and no errors is a success, whether the errors are null or empty"() {
        expect:
        response('x', true, null).outcome() == new Outcome.Success<>('x')
        response('x', true, []).outcome() == new Outcome.Success<>('x')
    }

    void "a response with data and errors is a partial result"() {
        expect:
        response('x', true, [BOOM]).outcome() == new Outcome.Partial<>('x', [BOOM])
    }

    void "a response without data is a failure, whether the data is null or absent, with the errors it carries"() {
        expect:
        response(null, true, [BOOM]).outcome() == new Outcome.Failure<>([BOOM])
        response(null, false, [BOOM]).outcome() == new Outcome.Failure<>([BOOM])
    }

    void "a response without data and without errors is a failure with no errors"() {
        expect:
        response(null, true, []).outcome() == new Outcome.Failure<>([])
        response(null, false, null).outcome() == new Outcome.Failure<>([])
    }

    void "an outcome of a response reads the data and the errors only: hasData and the HTTP response do not matter"() {
        expect:
        response('x', false, []).outcome() == new Outcome.Success<>('x')
        response('x', true, []).withHttpResponse(io.micronaut.http.HttpResponse.status(io.micronaut.http.HttpStatus.BAD_GATEWAY)).outcome() == new Outcome.Success<>('x')
    }

    void "the errors of an outcome are immutable and a copy of the list that was given"() {
        given:
        def source = [BOOM]
        def partial = new Outcome.Partial<String>('x', source)
        def failure = new Outcome.Failure<String>(source)
        source << GraphQLError.of('later')

        expect:
        partial.errors() == [BOOM]
        failure.errors() == [BOOM]

        when:
        partial.errors().add(BOOM)

        then:
        thrown(UnsupportedOperationException)

        when:
        failure.errors().clear()

        then:
        thrown(UnsupportedOperationException)
    }

    private static Class<? extends Throwable> rejection(Closure<?> create) {
        try {
            create.call()
            null
        } catch (RuntimeException e) {
            e.class
        }
    }

    void "an outcome that cannot exist is rejected"() {
        expect:
        rejection { new Outcome.Success<String>(null) } == NullPointerException
        rejection { new Outcome.Partial<String>(null, [BOOM]) } == NullPointerException
        rejection { new Outcome.Partial<String>('x', null) } == NullPointerException
        rejection { new Outcome.Partial<String>('x', []) } == IllegalArgumentException
        rejection { new Outcome.Failure<String>(null) } == NullPointerException
    }

    void "the outcome is not a property of the response: the components and the bean properties are unchanged"() {
        expect:
        GraphQLResponse.recordComponents*.name == ['data', 'hasData', 'errors', 'extensions', 'httpResponse']
        Introspector.getBeanInfo(GraphQLResponse).propertyDescriptors*.name.toSet() ==
                ['class', 'data', 'errors', 'partial', 'successStatus'].toSet()
    }

    void "the three kinds are the permitted subtypes of the outcome"() {
        expect:
        Outcome.permittedSubclasses*.simpleName.toSet() == ['Success', 'Partial', 'Failure'].toSet()
    }
}

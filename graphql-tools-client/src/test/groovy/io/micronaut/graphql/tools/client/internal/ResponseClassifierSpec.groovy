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
package io.micronaut.graphql.tools.client.internal

import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import spock.lang.Specification

import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException

/**
 * A status that the HTTP transport rejects before the client sees the response (the JDK transport of Micronaut cannot represent a status
 * outside the {@code HttpStatus} enum, such as 520, 521, 523 to 527 or 599) still reaches the caller: the transport exception carries the status
 * and names the setting to change.
 */
class ResponseClassifierSpec extends Specification {

    static final String SETTING = 'exception-on-error-status'
    static final String ADVICE = 'if exception-on-error-status is on for this client, set it to false to read such a response as a value'

    void "a rejected status #status carries its status and names the setting"() {
        given:
        def failure = new IllegalArgumentException("Invalid HTTP status code: $status")

        when:
        def e = ResponseClassifier.transportFailure(failure)

        then:
        e instanceof GraphQLTransportException
        e.status == status
        e.message.contains(ADVICE)
        !e.timeout
        e.cause.is(failure)

        where:
        status << [520, 527, 599]
    }

    void "a rejected status is found under #wrapper"() {
        given:
        def failure = wrap(new IllegalArgumentException('Invalid HTTP status code: 521'))

        when:
        def e = ResponseClassifier.transportFailure(failure)

        then:
        e.status == 521
        e.message.contains(ADVICE)
        e.cause.is(failure)

        where:
        wrapper                                 | wrap
        'a CompletionException'                 | { new CompletionException(it) }
        'an ExecutionException'                 | { new ExecutionException(it) }
        'two wrappers'                          | { new CompletionException(new RuntimeException('call failed', it)) }
    }

    void "an IllegalArgumentException that is not a rejected status keeps no status: #message"() {
        when:
        def e = ResponseClassifier.transportFailure(new CompletionException(new IllegalArgumentException((String) message)))

        then:
        e.status == GraphQLTransportException.NO_STATUS
        e.message.contains('The call failed: ')
        !e.message.contains(SETTING)

        where:
        message << [
                'Invalid HTTP status code: abc',
                'Invalid HTTP status code: 52',
                'Invalid HTTP status code: 5200',
                'Invalid HTTP status code: 520 from the edge',
                'the transport said: Invalid HTTP status code: 520',
                'Invalid HTTP status code: 520\n',
                'invalid argument',
                null,
        ]
    }

    void "only an IllegalArgumentException counts as a rejected status"() {
        expect:
        ResponseClassifier.transportFailure(new IllegalStateException('Invalid HTTP status code: 520')).status ==
                GraphQLTransportException.NO_STATUS
    }

    void "a timeout stays a timeout"() {
        when:
        def e = ResponseClassifier.transportFailure(new CompletionException(new TimeoutException('read timed out')))

        then:
        e.timeout
        e.status == GraphQLTransportException.NO_STATUS
        e.message.contains('The call timed out: ')
    }
}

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
package example.client

import groovy.transform.CompileStatic
import io.micronaut.context.BeanContext
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.IgnoreIf
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.CompletableFuture

@CompileStatic
@GraphQLClient(value = '/', schema = 'server')
interface InheritedBase {
    @GraphQLOperation('query EchoLong($value: Long!) { echoLong(value: $value) }')
    Long blocking(Long value)

    @GraphQLOperation('query EchoLong($value: Long!) { echoLong(value: $value) }')
    CompletableFuture<Long> future(Long value)

    @GraphQLOperation('query EchoLong($value: Long!) { echoLong(value: $value) }')
    Publisher<Long> reactive(Long value)
}

@CompileStatic
@GraphQLClient(value = '/', endpoint = '/not-the-base', schema = 'server')
interface InheritedChild extends InheritedBase {
}

@CompileStatic
@GraphQLClient(id = '/', webSocketEndpoint = '/open-subscriptions', schema = 'ticks')
interface InheritedBaseTicks {
    @GraphQLOperation('subscription Ticks($count: Int) { ticks(count: $count) }')
    Publisher<Integer> ticks(int count)
}

@CompileStatic
@GraphQLClient(id = '/', webSocketEndpoint = '/not-the-base', schema = 'ticks')
interface InheritedChildTicks extends InheritedBaseTicks {
}

/**
 * A client that extends another client does not get its operations, whichever of the two is called first. Each feature starts its
 * own application, so that no client was called before.
 */
@MicronautTest(rebuildContext = true)
class InheritedOperationTest extends Specification {

    private static final Duration WAIT = Duration.ofSeconds(10)

    @Inject
    BeanContext context

    InheritedBase base

    @Inject
    InheritedChild child

    InheritedBaseTicks baseTicks

    @Inject
    InheritedChildTicks childTicks

    // a child is a bean of the parent type too, so the parent is picked from the beans of that type
    def setup() {
        base = context.getBeansOfType(InheritedBase).find { !(it instanceof InheritedChild) }
        baseTicks = context.getBeansOfType(InheritedBaseTicks).find { !(it instanceof InheritedChildTicks) }
    }

    def 'the child has no operation after the parent was called'() {
        when:
        theParentAnswers()

        then:
        theChildFails()
    }

    def 'the child has no operation before the parent was called'() {
        when:
        theChildFails()

        then:
        theParentAnswers()
    }

    @IgnoreIf({ System.getProperty('graphql.test.http-client') == 'jdk' }) // the JDK HTTP client has no WebSocket support
    def 'the child has no subscription after the parent was called'() {
        when:
        def ticks = Flux.from(baseTicks.ticks(1)).collectList().block(WAIT)

        then:
        ticks == [1]
        assertMissing { childTicks.ticks(1) }
    }

    @IgnoreIf({ System.getProperty('graphql.test.http-client') == 'jdk' }) // the JDK HTTP client has no WebSocket support
    def 'the child has no subscription before the parent was called'() {
        when:
        assertMissing { childTicks.ticks(1) }

        then:
        Flux.from(baseTicks.ticks(1)).collectList().block(WAIT) == [1]
    }

    private boolean theParentAnswers() {
        assert base.blocking(1L) == 1L
        assert base.future(2L).join() == 2L
        assert Flux.from(base.reactive(3L)).blockFirst(WAIT) == 3L
        true
    }

    private boolean theChildFails() {
        assertMissing { child.blocking(1L) }
        assertMissing { child.future(2L) }
        assertMissing { child.reactive(3L) }
    }

    private static boolean assertMissing(Closure<?> call) {
        try {
            call()
        } catch (GraphQLClientException failure) {
            assert failure.code == GraphQLClientException.MISSING_OPERATION
            assert failure.message.contains('declare it on the client interface itself')
            return true
        }
        throw new AssertionError((Object) 'The call succeeded')
    }
}

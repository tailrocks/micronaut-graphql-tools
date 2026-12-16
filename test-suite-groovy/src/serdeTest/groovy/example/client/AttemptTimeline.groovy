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
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.ResponseFilter
import io.micronaut.http.annotation.ServerFilter
import org.opentest4j.AssertionFailedError

import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Records every request and response of the GraphQL endpoint with its time and thread, so that a failed test explains itself:
 * {@code diagnose} rethrows a failure with the timeline of the attempts, the time the test took and the state of the event loop
 * and executor threads.
 */
@CompileStatic
@ServerFilter('/graphql')
class AttemptTimeline {

    private final ConcurrentLinkedQueue<String> events = new ConcurrentLinkedQueue<>()
    private volatile long started = System.nanoTime()

    @RequestFilter
    void request(HttpRequest<?> request) {
        events.add("${stamp()} server received ${request.methodName} ${request.path}".toString())
    }

    @ResponseFilter
    void response(HttpResponse<?> response) {
        events.add("${stamp()} server answered ${response.status.code}".toString())
    }

    def <T> T diagnose(String test, Closure<T> body) {
        events.clear()
        started = System.nanoTime()
        try {
            return body.call()
        } catch (Throwable failure) {
            throw new AssertionFailedError("$test failed after ${elapsed()} ms on ${Thread.currentThread().name}: $failure\nserver timeline:\n${events.join('\n')}\nthreads:\n${threads()}", failure)
        }
    }

    private String stamp() {
        String.format('%6d ms [%s]', elapsed(), Thread.currentThread().name)
    }

    private long elapsed() {
        (System.nanoTime() - started).intdiv(1_000_000)
    }

    private static String threads() {
        Thread.allStackTraces.entrySet()
                .findAll { it.key.name.matches('.*(EventLoop|executor|Test worker|scheduled).*') }
                .collect { "${it.key.name} ${it.key.state} " + it.value.take(4).join(' < ') }
                .sort()
                .join('\n')
    }
}

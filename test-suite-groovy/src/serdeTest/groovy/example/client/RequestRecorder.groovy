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
import io.micronaut.core.annotation.Nullable
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.ServerFilter

import java.util.concurrent.atomic.AtomicInteger

/**
 * A server filter in front of the GraphQL endpoint of the application: it records what the clients of the tests send, and it
 * answers 503 to the next requests when a test asks for failures, and 400 with a GraphQL errors body when it asks for rejections.
 */
// tag::recorder[]
@CompileStatic
@ServerFilter('/graphql')
class RequestRecorder {

    private static final String REJECTION = '{"errors":[{"message":"rejected by the test"}]}'

    private final AtomicInteger requests = new AtomicInteger()
    private final AtomicInteger failures = new AtomicInteger()
    private final AtomicInteger rejections = new AtomicInteger()
    private volatile HttpRequest<?> last

    @RequestFilter
    @Nullable
    HttpResponse<?> record(HttpRequest<?> request) {
        requests.incrementAndGet()
        last = request
        if (failures.getAndUpdate { int left -> Math.max(0, left - 1) } > 0) {
            return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE)
        }
        if (rejections.getAndUpdate { int left -> Math.max(0, left - 1) } > 0) {
            return HttpResponse.status(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON_TYPE).body(REJECTION)
        }
        null
    }

    void failNext(int count) {
        failures.set(count)
    }

    void rejectNext(int count) {
        rejections.set(count)
    }

    int requests() {
        requests.get()
    }

    @Nullable
    String header(String name) {
        last == null ? null : last.headers.get(name)
    }

    /** Every value of the header of the last request, so that a repeated header shows as repeated. */
    List<String> headers(String name) {
        last == null ? [] : last.headers.getAll(name)
    }
}
// end::recorder[]

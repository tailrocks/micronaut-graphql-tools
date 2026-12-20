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
package example.client;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.util.concurrent.CompletableFuture;

/**
 * A server filter in front of the GraphQL endpoint of the application: a test that holds it keeps the next requests waiting
 * until it releases them, so that a call is in flight for as long as the test needs.
 */
@ServerFilter("/graphql")
public class ResponseGate {

    private volatile CompletableFuture<Void> released = CompletableFuture.completedFuture(null);

    @RequestFilter
    public Publisher<HttpResponse<?>> waitForRelease() {
        return Mono.fromFuture(released).then(Mono.empty());
    }

    /** Keeps the requests that arrive from now on waiting, until {@link #release()}. */
    public void hold() {
        released = new CompletableFuture<>();
    }

    /** Lets the waiting requests, and the ones that follow, go on. */
    public void release() {
        released.complete(null);
    }

}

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
package io.micronaut.graphql.tools.client.call;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Post;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A server that holds every request of {@code /hold} until the test releases them, and counts how many requests it holds at once.
 */
@Controller
public class HoldController {

    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();
    private final Semaphore arrivals = new Semaphore(0);
    private volatile CompletableFuture<Boolean> release = new CompletableFuture<>();

    /**
     * Forgets the earlier requests and holds the next ones.
     */
    public void reset() {
        inFlight.set(0);
        maxInFlight.set(0);
        arrivals.drainPermits();
        release = new CompletableFuture<>();
    }

    /**
     * Answers every held request and every later one.
     */
    public void release() {
        release.complete(true);
    }

    /**
     * Waits until requests have reached the server.
     *
     * @param count   the number of requests
     * @param seconds the longest wait
     * @return {@code true} when that many requests arrived
     * @throws InterruptedException when the wait is interrupted
     */
    public boolean awaitArrivals(int count, long seconds) throws InterruptedException {
        return arrivals.tryAcquire(count, seconds, TimeUnit.SECONDS);
    }

    /**
     * Waits for requests for a short time, to show that none arrives.
     *
     * @param count  the number of requests
     * @param millis the wait
     * @return {@code true} when that many requests arrived
     * @throws InterruptedException when the wait is interrupted
     */
    public boolean awaitArrivalsBriefly(int count, long millis) throws InterruptedException {
        return arrivals.tryAcquire(count, millis, TimeUnit.MILLISECONDS);
    }

    public int maxInFlight() {
        return maxInFlight.get();
    }

    @Post("/hold")
    public Publisher<HttpResponse<String>> hold() {
        int now = inFlight.incrementAndGet();
        maxInFlight.accumulateAndGet(now, Math::max);
        arrivals.release();
        return Mono.fromFuture(release)
                .doFinally(signal -> inFlight.decrementAndGet())
                .map(ignored -> HttpResponse.ok("{\"data\":{\"a\":1}}").contentType(MediaType.APPLICATION_JSON_TYPE));
    }
}

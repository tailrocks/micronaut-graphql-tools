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
package io.micronaut.graphql.tools.tck;

import graphql.ExecutionResult;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderCache;
import org.reactivestreams.Publisher;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The checks of the cache that executions share for a batch loader, run by each example suite against its own fixtures of the
 * scenario {@code shared-data-loader}: a second request is answered from the cache, the size bounds it, a
 * failure is not cached, two executions that load the same key share one batch call, a joiner is not stranded when the
 * execution that loads is cancelled, a failure of the load reaches the joiner and a loader with the partitioned scope keeps one cache
 * for each partition, and a reset of every shared cache empties them all. The other behavior of the partitioned scope (fail closed, startup codes) is covered by a unit spec and corpus cases. The checks call the {@code GraphQLInvocation}
 * bean directly, so that an execution can be started, held and cancelled. Each check starts the application of its own. The batch
 * function of the fixtures can be held until {@code sharedRelease}, which makes the overlap of two executions deterministic.
 */
public final class SharedDataLoaderTck {

    private static final String COUNTS = "{ sharedBatches sharedSeen sharedPending sharedHits sharedCoalesced sharedMisses sharedPartBatches sharedPartSeen }";
    private static final long SECONDS = 10;

    private static final List<String> CHECKS = List.of(
            "second-request-skips-the-batch-function",
            "size-bound-evicts-the-least-recently-used",
            "failure-is-not-cached",
            "concurrent-executions-share-one-batch-call",
            "cancelled-owner-does-not-strand-the-joiner",
            "failed-load-fails-the-joiner",
            "partitions-do-not-share-values",
            "invalidation-drops-keys-and-loaders",
            "invalidation-during-a-load-stores-nothing",
            "reset-empties-every-shared-cache",
            "partitioned-map-keeps-its-lookup-rules",
            "contributor-loader-caches-nothing-in-a-subscription",
            "failed-value-is-not-cached",
            "failed-result-map-fails-the-load",
            "joined-executions-go-on-in-parallel");

    // The checks that prove the loader beans, the DataLoader parameters and the invalidation bean bind from the language of a suite:
    // the rest test the store, which does not depend on the language, and run in the Java suite only. The time to live is not checked
    // here: the unit specification of the store proves it with a fake clock.
    private static final List<String> BINDING_CHECKS = List.of(
            "second-request-skips-the-batch-function",
            "concurrent-executions-share-one-batch-call",
            "invalidation-drops-keys-and-loaders",
            "invalidation-during-a-load-stores-nothing",
            "reset-empties-every-shared-cache",
            "contributor-loader-caches-nothing-in-a-subscription",
            "joined-executions-go-on-in-parallel");

    private SharedDataLoaderTck() {
    }

    /**
     * @return the names of all the checks, which the Java suite runs
     */
    public static List<String> checks() {
        return CHECKS;
    }

    /**
     * @return the names of the checks that prove that loader beans and {@code DataLoader} parameters bind from the language of a
     * suite, which the Kotlin and Groovy suites run
     */
    public static List<String> bindingChecks() {
        return BINDING_CHECKS;
    }

    /**
     * Runs one check against a fresh application.
     *
     * @param check one of {@link #checks()}
     */
    public static void run(String check) {
        if (!CHECKS.contains(check)) {
            throw new IllegalArgumentException("No such check: " + check);
        }
        try (ApplicationContext context = ApplicationContext.builder().properties(Tck.applicationProperties("shared-data-loader")).start()) {
            GraphQLInvocation invocation = context.getBean(GraphQLInvocation.class);
            switch (check) {
                case "second-request-skips-the-batch-function" -> secondRequestSkipsTheBatchFunction(invocation);
                case "size-bound-evicts-the-least-recently-used" -> sizeBoundEvicts(invocation);
                case "failure-is-not-cached" -> failureIsNotCached(invocation);
                case "concurrent-executions-share-one-batch-call" -> concurrentExecutionsShare(invocation);
                case "cancelled-owner-does-not-strand-the-joiner" -> cancelledOwner(invocation);
                case "failed-load-fails-the-joiner" -> failedLoad(invocation);
                case "invalidation-drops-keys-and-loaders" -> invalidationDropsKeys(invocation, context.getBean(GraphQLSharedLoaderCache.class));
                case "invalidation-during-a-load-stores-nothing" -> invalidationDuringALoad(invocation, context.getBean(GraphQLSharedLoaderCache.class));
                case "reset-empties-every-shared-cache" -> resetEmptiesEveryCache(invocation, context.getBean(GraphQLSharedLoaderCache.class));
                case "partitioned-map-keeps-its-lookup-rules" -> partitionedLookupRules(invocation);
                case "contributor-loader-caches-nothing-in-a-subscription" -> subscriptionContributorLoader(invocation);
                case "failed-value-is-not-cached" -> failedValueIsNotCached(invocation);
                case "failed-result-map-fails-the-load" -> failedResultMap(invocation);
                case "joined-executions-go-on-in-parallel" -> joinedExecutionsGoOnInParallel(invocation);
                default -> partitionsDoNotShare(invocation);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(check + ": interrupted", e);
        }
    }

    private static void secondRequestSkipsTheBatchFunction(GraphQLInvocation invocation) {
        expect(List.of("v:a", "v:b"), get(invocation, "a", "b"), "the first request");
        expect(1, count(invocation, "sharedBatches"), "batch calls after the first request");
        expect(List.of("v:b", "v:a"), get(invocation, "b", "a"), "the second request, answered from the cache");
        expect(1, count(invocation, "sharedBatches"), "batch calls after the second request");
        expect(List.of("v:b", "v:c"), get(invocation, "b", "c"), "a request with a cached and a new key");
        expect(2, count(invocation, "sharedBatches"), "batch calls after the third request");
        expect(List.of("a", "b", "c"), data(invocation).get("sharedSeen"), "the keys the batch function saw");
        expect(3, count(invocation, "sharedHits"), "keys answered by the cache");
        expect(3, count(invocation, "sharedMisses"), "keys sent to the batch function");
    }

    private static void sizeBoundEvicts(GraphQLInvocation invocation) {
        get(invocation, "a");
        get(invocation, "b");
        get(invocation, "c");
        expect(3, count(invocation, "sharedBatches"), "batch calls for three keys");
        get(invocation, "a");
        expect(4, count(invocation, "sharedBatches"), "a was the least recently used, so it is loaded again");
        get(invocation, "c");
        expect(4, count(invocation, "sharedBatches"), "c is still cached");
        expect(List.of("a", "b", "c", "a"), data(invocation).get("sharedSeen"), "the keys the batch function saw");
    }

    private static void failureIsNotCached(GraphQLInvocation invocation) {
        expect(true, runPlain(invocation, "{ sharedFailNext }").getErrors().isEmpty(), "the next batch call is set to fail");
        ExecutionResult failed = runPlain(invocation, "{ sharedGet(keys: [\"a\"]) }");
        expect(false, failed.getErrors().isEmpty(), "the load fails");
        expect(1, count(invocation, "sharedBatches"), "batch calls after the failure");
        expect(List.of("v:a"), get(invocation, "a"), "the next request loads again");
        expect(2, count(invocation, "sharedBatches"), "batch calls after the retry");
        get(invocation, "a");
        expect(2, count(invocation, "sharedBatches"), "the value that was loaded is cached");
    }

    private static void concurrentExecutionsShare(GraphQLInvocation invocation) throws InterruptedException {
        run(invocation, "{ sharedHold(on: true) }");
        CompletableFuture<ExecutionResult> owner = start(invocation, "k");
        awaitCount(invocation, "sharedPending", 1);
        CompletableFuture<ExecutionResult> joiner = start(invocation, "k");
        awaitCount(invocation, "sharedCoalesced", 1);
        expect(1, count(invocation, "sharedBatches"), "batch calls while both executions wait");
        run(invocation, "{ sharedRelease(fail: false) }");
        expect(List.of("v:k"), valueOf(owner), "the execution that loads");
        expect(List.of("v:k"), valueOf(joiner), "the execution that joined the load");
        expect(1, count(invocation, "sharedBatches"), "batch calls for two concurrent executions");
        expect(List.of("k"), data(invocation).get("sharedSeen"), "the keys the batch function saw");
        run(invocation, "{ sharedHold(on: false) }");
        expect(List.of("v:k"), get(invocation, "k"), "a later request");
        expect(1, count(invocation, "sharedBatches"), "the value of the load is cached");
    }

    private static void cancelledOwner(GraphQLInvocation invocation) throws InterruptedException {
        run(invocation, "{ sharedHold(on: true) }");
        Disposable owner = Mono.from(invoke(invocation, "{ sharedGet(keys: [\"k\"]) }", Map.of())).subscribe();
        awaitCount(invocation, "sharedPending", 1);
        CompletableFuture<ExecutionResult> joiner = start(invocation, "k");
        awaitCount(invocation, "sharedCoalesced", 1);
        owner.dispose();
        run(invocation, "{ sharedRelease(fail: false) }");
        expect(List.of("v:k"), valueOf(joiner), "the joiner of a load whose execution was cancelled");
        expect(1, count(invocation, "sharedBatches"), "batch calls");
    }

    private static void failedLoad(GraphQLInvocation invocation) throws InterruptedException {
        run(invocation, "{ sharedHold(on: true) }");
        CompletableFuture<ExecutionResult> owner = start(invocation, "k");
        awaitCount(invocation, "sharedPending", 1);
        CompletableFuture<ExecutionResult> joiner = start(invocation, "k");
        awaitCount(invocation, "sharedCoalesced", 1);
        run(invocation, "{ sharedRelease(fail: true) }");
        expect(false, await(owner).getErrors().isEmpty(), "the execution that loads fails");
        expect(false, await(joiner).getErrors().isEmpty(), "the joiner gets the failure of the load");
        run(invocation, "{ sharedHold(on: false) }");
        expect(List.of("v:k"), get(invocation, "k"), "nothing was cached, so the next request loads again");
        expect(2, count(invocation, "sharedBatches"), "batch calls");
    }

    private static void partitionedLookupRules(GraphQLInvocation invocation) {
        expect(List.of("v:Mixed"), part(invocation, "one", "Mixed"), "the map answers the key in any case");
    }

    private static void subscriptionContributorLoader(GraphQLInvocation invocation) {
        ExecutionResult result = runPlain(invocation, "subscription { sharedEvents(count: 3) { value } }");
        List<ExecutionResult> events = Flux.from(result.<Publisher<ExecutionResult>>getData()).collectList().block(Duration.ofSeconds(SECONDS));
        expect(3, events.size(), "the events");
        for (ExecutionResult event : events) {
            expect(Map.of("sharedEvents", Map.of("value", "v:k")), event.getData(), "an event");
        }
        expect(3, count(invocation, "sharedBatches"), "each event loads the key again");
    }

    private static void failedValueIsNotCached(GraphQLInvocation invocation) {
        expect(false, runPlain(invocation, "{ sharedGet(keys: [\"failed-value\"]) }").getErrors().isEmpty(), "the load fails");
        expect(List.of("v:failed-value"), get(invocation, "failed-value"), "the next request loads again");
        expect(2, count(invocation, "sharedBatches"), "batch calls");
    }

    private static void failedResultMap(GraphQLInvocation invocation) {
        expect(false, runPlain(invocation, "{ sharedGet(keys: [\"failed-map\"]) }").getErrors().isEmpty(), "the load fails");
        expect(List.of("v:failed-map"), get(invocation, "failed-map"), "the next request loads again");
        expect(2, count(invocation, "sharedBatches"), "batch calls");
    }

    private static void joinedExecutionsGoOnInParallel(GraphQLInvocation invocation) throws InterruptedException {
        run(invocation, "{ sharedHold(on: true) }");
        String query = "{ sharedBox(key: \"k\") { met } }";
        CompletableFuture<ExecutionResult> owner = Mono.from(invoke(invocation, query, Map.of())).toFuture();
        awaitCount(invocation, "sharedPending", 1);
        CompletableFuture<ExecutionResult> joiner = Mono.from(invoke(invocation, query, Map.of())).toFuture();
        awaitCount(invocation, "sharedCoalesced", 1);
        run(invocation, "{ sharedRelease(fail: false) }");
        for (CompletableFuture<ExecutionResult> execution : List.of(owner, joiner)) {
            Map<String, Object> data = await(execution).getData();
            expect(Map.of("met", true), data.get("sharedBox"), "the field below the value ran while that of the other execution ran");
        }
    }

    private static void partitionsDoNotShare(GraphQLInvocation invocation) {
        expect(List.of("v:a"), part(invocation, "one", "a"), "the first load, in partition one");
        expect(1, count(invocation, "sharedPartBatches"), "batch calls after the first load");
        expect(List.of("v:a"), part(invocation, "two", "a"), "the same key in partition two");
        expect(2, count(invocation, "sharedPartBatches"), "partition two does not see the value of partition one");
        expect(List.of("v:a"), part(invocation, "one", "a"), "partition one again");
        expect(List.of("v:a"), part(invocation, "two", "a"), "partition two again");
        expect(2, count(invocation, "sharedPartBatches"), "each partition shares the value between its executions");
        expect(List.of("a", "a"), data(invocation).get("sharedPartSeen"), "the batch function sees the plain keys, not the partition");
    }

    private static void invalidationDropsKeys(GraphQLInvocation invocation, GraphQLSharedLoaderCache cache) {
        get(invocation, "a", "b");
        expect(1, count(invocation, "sharedBatches"), "batch calls for the first request");
        cache.invalidate("sharedValueLoader", "a");
        expect(List.of("v:a", "v:b"), get(invocation, "a", "b"), "the request after one key was dropped");
        expect(2, count(invocation, "sharedBatches"), "only the dropped key is loaded again");
        expect(List.of("a", "b", "a"), data(invocation).get("sharedSeen"), "the keys the batch function saw");
        cache.invalidate("sharedValueLoader", List.of("a", "b"));
        get(invocation, "a", "b");
        expect(3, count(invocation, "sharedBatches"), "both keys are loaded again after several keys were dropped");
        cache.invalidateAll("sharedValueLoader");
        get(invocation, "a");
        expect(4, count(invocation, "sharedBatches"), "a key is loaded again after the loader was emptied");

        expect(List.of("v:x"), part(invocation, "one", "x"), "the first partition");
        expect(List.of("v:x"), part(invocation, "two", "x"), "the second partition");
        expect(2, count(invocation, "sharedPartBatches"), "one batch call for each partition");
        cache.invalidate("sharedPartLoader", "x");
        part(invocation, "one", "x");
        part(invocation, "two", "x");
        expect(4, count(invocation, "sharedPartBatches"), "a key is dropped in every partition");

        cache.invalidateAll();
        get(invocation, "a");
        part(invocation, "one", "x");
        expect(5, count(invocation, "sharedBatches"), "invalidateAll() empties the first loader");
        expect(5, count(invocation, "sharedPartBatches"), "invalidateAll() empties the partitioned loader");

        String unknown = failureOf(() -> cache.invalidate("noSuchLoader", "a"));
        expect(true, unknown.contains("'noSuchLoader'") && unknown.contains("sharedValueLoader"), "the error of an unknown name: " + unknown);
    }

    private static void invalidationDuringALoad(GraphQLInvocation invocation, GraphQLSharedLoaderCache cache) throws InterruptedException {
        run(invocation, "{ sharedHold(on: true) }");
        CompletableFuture<ExecutionResult> owner = start(invocation, "k");
        awaitCount(invocation, "sharedPending", 1);
        CompletableFuture<ExecutionResult> joiner = start(invocation, "k");
        awaitCount(invocation, "sharedCoalesced", 1);
        cache.invalidate("sharedValueLoader", "k");
        run(invocation, "{ sharedRelease(fail: false) }");
        expect(List.of("v:k"), valueOf(owner), "the execution that loads still gets its value");
        expect(List.of("v:k"), valueOf(joiner), "the execution that joined still gets the value");
        expect(1, count(invocation, "sharedBatches"), "batch calls for the two executions");
        run(invocation, "{ sharedHold(on: false) }");
        expect(List.of("v:k"), get(invocation, "k"), "a later request");
        expect(2, count(invocation, "sharedBatches"), "the result of the invalidated load was not stored, so the key is loaded again");
        get(invocation, "k");
        expect(2, count(invocation, "sharedBatches"), "the new load is stored");
    }

    private static String failureOf(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        throw new AssertionError("the call did not fail");
    }

    private static void resetEmptiesEveryCache(GraphQLInvocation invocation, GraphQLSharedLoaderCache cache) {
        expect(List.of("v:a"), get(invocation, "a"), "the first request");
        expect(List.of("v:a"), get(invocation, "a"), "the second request, answered from the cache");
        expect(1, count(invocation, "sharedBatches"), "batch calls before the reset");
        expect(List.of("v:a"), part(invocation, "one", "a"), "the first load of the partitioned loader");
        expect(1, count(invocation, "sharedPartBatches"), "batch calls of the partitioned loader before the reset");
        cache.invalidateAll();
        expect(List.of("v:a"), get(invocation, "a"), "the request after the reset");
        expect(2, count(invocation, "sharedBatches"), "the reset empties the cache of the loader");
        expect(List.of("v:a"), part(invocation, "one", "a"), "the load of the partitioned loader after the reset");
        expect(2, count(invocation, "sharedPartBatches"), "the reset empties the cache of the partitioned loader");
    }

    private static Object part(GraphQLInvocation invocation, String partition, String key) {
        ExecutionResult result = Mono.from(invoke(invocation, "query($p: String) { sharedPartGet(partition: $p, keys: [\"" + key + "\"]) }",
                Map.of("p", partition))).block(Duration.ofSeconds(SECONDS));
        if (result == null || !result.getErrors().isEmpty()) {
            throw new AssertionError("the operation failed: " + (result == null ? "no result" : result.getErrors()));
        }
        Map<String, Object> data = result.getData();
        return data.get("sharedPartGet");
    }

    private static CompletableFuture<ExecutionResult> start(GraphQLInvocation invocation, String key) {
        return Mono.from(invoke(invocation, "{ sharedGet(keys: [\"" + key + "\"]) }", Map.of())).toFuture();
    }

    private static ExecutionResult await(CompletableFuture<ExecutionResult> future) {
        try {
            return future.get(SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new AssertionError("the execution did not complete: " + e, e);
        }
    }

    private static Object valueOf(CompletableFuture<ExecutionResult> future) {
        ExecutionResult result = await(future);
        if (!result.getErrors().isEmpty()) {
            throw new AssertionError("the execution failed: " + result.getErrors());
        }
        Map<String, Object> data = result.getData();
        return data.get("sharedGet");
    }

    private static Object get(GraphQLInvocation invocation, String... keys) {
        StringBuilder list = new StringBuilder();
        for (String key : keys) {
            list.append(list.isEmpty() ? "" : ", ").append('"').append(key).append('"');
        }
        return run(invocation, "{ sharedGet(keys: [" + list + "]) }").get("sharedGet");
    }

    private static Map<String, Object> run(GraphQLInvocation invocation, String query) {
        ExecutionResult result = runPlain(invocation, query);
        if (!result.getErrors().isEmpty()) {
            throw new AssertionError("the operation failed: " + query + " " + result.getErrors());
        }
        return result.getData();
    }

    private static ExecutionResult runPlain(GraphQLInvocation invocation, String query) {
        ExecutionResult result = block(invocation, query);
        if (result == null) {
            throw new AssertionError("no result for " + query);
        }
        return result;
    }

    private static ExecutionResult block(GraphQLInvocation invocation, String query) {
        return Mono.from(invoke(invocation, query, Map.of())).block(Duration.ofSeconds(SECONDS));
    }

    private static Publisher<ExecutionResult> invoke(GraphQLInvocation invocation, String query, Map<String, Object> variables) {
        return invocation.invoke(new GraphQLInvocationData(query, null, variables), null, null);
    }

    private static Map<String, Object> data(GraphQLInvocation invocation) {
        return run(invocation, COUNTS);
    }

    private static int count(GraphQLInvocation invocation, String field) {
        return ((Number) data(invocation).get(field)).intValue();
    }

    private static void awaitCount(GraphQLInvocation invocation, String field, int expected) throws InterruptedException {
        Wire.until(expected, () -> count(invocation, field), Duration.ofSeconds(SECONDS), "the counter " + field);
    }

    private static void expect(Object expected, Object actual, Object context) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">: " + context);
        }
    }
}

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
package io.micronaut.graphql.tools.client.testing;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A GraphQL server for tests of a client, built on the JDK {@code HttpServer}. It binds a free port of the loopback address, matches
 * the path of a request exactly, records each request that reaches it when it arrives and answers from the rules that the test sets.
 *
 * <pre>{@code
 * try (GraphQLStubServer server = GraphQLStubServer.start("/graphql")) {
 *     server.on(RequestMatcher.operation("GetOrder")).thenData("{\"order\":{\"id\":\"1\"}}");
 *     // ... call the client with server.getEndpoint() ...
 *     RecordedRequest request = server.getOnlyRequest();
 * }
 * }</pre>
 *
 * <p>The defaults are strict, so that a mistake in the client or in the test fails visibly. A request on another path than the
 * endpoint or a route answers {@code 404}, and a request on a served path that no rule answers gets a {@code 500} that names it;
 * both are recorded. A later rule wins over an earlier one.</p>
 *
 * <p>A request target that the JDK HTTP parser rejects never reaches the server: the JDK answers it itself and it is not recorded.
 * A doubled slash is the usual case: {@code //graphql} is answered {@code 400}, and {@code OPTIONS *} gets a {@code 404} of the
 * JDK, with no entry in {@link #getRequests()}.</p>
 *
 * <p>A reply function runs on a virtual thread, so any number of replies can be blocked at once. The server is safe to use from
 * several threads. It is {@link AutoCloseable} without a checked exception, so it works with try-with-resources, Kotlin
 * {@code use} and Spock {@code @AutoCleanup}.</p>
 */
@Experimental
public final class GraphQLStubServer implements AutoCloseable {

    private static final Duration JOIN_TIMEOUT = Duration.ofSeconds(5);

    private final HttpServer http;
    private final ExecutorService executor;
    private final JsonMapper mapper;
    private final Set<String> servedPaths;
    private final String endpointPath;
    private final URI baseUri;

    // One lock guards the rules, the recorded requests, the running handlers and the lifecycle flags. Nothing blocks while it is held:
    // reply functions, sleeps and socket I/O all run outside it.
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition arrived = lock.newCondition();
    private final List<Rule> rules = new ArrayList<>();
    private final List<RecordedRequest> requests = new ArrayList<>();
    private final Set<Thread> running = new HashSet<>();
    private long generation;
    private boolean stopped;
    private boolean closed;

    private GraphQLStubServer(String endpointPath, Set<String> servedPaths, JsonMapper mapper, InetAddress host) {
        this.endpointPath = endpointPath;
        this.servedPaths = Set.copyOf(servedPaths);
        this.mapper = mapper;
        try {
            this.http = HttpServer.create(new InetSocketAddress(host, 0), 1024);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start the stub server on " + host, e);
        }
        int port = http.getAddress().getPort();
        this.executor = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("graphql-stub-" + port + "-", 0).factory());
        http.setExecutor(executor);
        http.createContext("/", this::handle);
        http.start();
        // The URI is built after the start: stop(0) of a server that was never started leaves its selector open, and nothing can close a
        // server whose constructor threw. From here a failure stops the started server and its executor.
        try {
            this.baseUri = baseUri(host, port);
        } catch (RuntimeException e) {
            http.stop(0);
            executor.shutdownNow();
            throw e;
        }
    }

    // The URI that a client uses: a wildcard address is bound but cannot be called, so it is the loopback address; an IPv6 literal gets its
    // brackets from the URI constructor, and its scope id, which a URI cannot carry, is left out.
    private static URI baseUri(InetAddress bound, int port) {
        InetAddress reachable = bound.isAnyLocalAddress() ? InetAddress.getLoopbackAddress() : bound;
        String address = reachable.getHostAddress();
        int scope = address.indexOf('%');
        try {
            return new URI("http", null, scope >= 0 ? address.substring(0, scope) : address, port, null, null, null);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("cannot build the URI of the address " + bound, e);
        }
    }

    /**
     * Starts a server whose GraphQL endpoint is {@code endpointPath}.
     *
     * @param endpointPath the exact path, starting with {@code /}
     * @return the started server
     * @throws IllegalArgumentException when the path is not a legal US-ASCII URI path that starts with a single {@code /}, or has a
     *                                  query or a fragment
     */
    public static GraphQLStubServer start(String endpointPath) {
        return builder().endpoint(endpointPath).build();
    }

    /**
     * Starts a server and answers every request on the endpoint with {@code reply}. The reply is the default: a rule added later wins
     * for the requests that its matcher accepts, and the others still get this reply. {@link #reset()} removes it, like any rule.
     *
     * @param endpointPath the exact path, starting with {@code /}
     * @param reply        the default reply
     * @return the started server
     * @throws NullPointerException when {@code reply} is {@code null}, before a server is started
     */
    public static GraphQLStubServer start(String endpointPath, Reply reply) {
        Objects.requireNonNull(reply, "reply");
        return start(endpointPath).replyWith(reply);
    }

    /**
     * Returns a builder for a server with more than one path, a JSON mapper of your own or another address.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Starts a rule: the requests that {@code matcher} accepts are answered as the returned {@link Stubbing} says. A later rule wins
     * over an earlier one; a rule that has no reply left is skipped.
     *
     * @param matcher the matcher of the rule
     * @return the next step of the rule
     */
    public Stubbing on(RequestMatcher matcher) {
        Objects.requireNonNull(matcher, "matcher");
        return new Rules(matcher);
    }

    /**
     * Answers every request with {@code reply}: a rule on {@link RequestMatcher#any()}.
     *
     * @param reply the reply
     * @return this server
     */
    public GraphQLStubServer replyWith(Reply reply) {
        return on(RequestMatcher.any()).thenReply(reply);
    }

    /**
     * Answers every request with the result of {@code function}: a rule on {@link RequestMatcher#any()}. The function runs on a virtual
     * thread and may block or throw, as it does for {@link Stubbing#thenAnswer(ReplyFunction)}.
     *
     * @param function the function
     * @return this server
     * @throws NullPointerException when the function is {@code null}
     */
    public GraphQLStubServer replyWith(ReplyFunction function) {
        return on(RequestMatcher.any()).thenAnswer(function);
    }

    /**
     * Returns the address of the server without a path, such as {@code http://127.0.0.1:41234}. A server that is bound to a wildcard
     * address is reached through the loopback address, which is what this URI names.
     *
     * @return the base URI
     */
    public URI getBaseUri() {
        return baseUri;
    }

    /**
     * Returns the URI of the GraphQL endpoint: the base URI and the endpoint path.
     *
     * @return the endpoint URI
     */
    public URI getEndpoint() {
        return baseUri.resolve(endpointPath);
    }

    /**
     * Returns the port that the server listens on. It does not change in the life of the server, also over {@link #reset()}.
     *
     * @return the port
     */
    public int getPort() {
        return http.getAddress().getPort();
    }

    /**
     * Returns the requests received since the last {@link #reset()}, in arrival order, the {@code 404} ones included. The list is an
     * immutable snapshot.
     *
     * @return the requests
     */
    public List<RecordedRequest> getRequests() {
        lock.lock();
        try {
            return List.copyOf(requests);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the one request received since the last reset.
     *
     * @return the request
     * @throws AssertionError when the server received no request or more than one, with a list of what it received
     */
    public RecordedRequest getOnlyRequest() {
        List<RecordedRequest> received = getRequests();
        if (received.size() != 1) {
            throw new AssertionError("expected exactly one request, but the server received "
                    + (received.isEmpty() ? "no request" : received.size() + " requests:" + describe(received)));
        }
        return received.get(0);
    }

    /**
     * Returns the requests that were sent to this exact path.
     *
     * @param path the path
     * @return the requests, in arrival order
     */
    public List<RecordedRequest> requestsTo(String path) {
        return getRequests().stream().filter(request -> request.path().equals(path)).toList();
    }

    /**
     * Waits until at least {@code count} requests have arrived. A request counts when it arrives, also while its reply is blocked.
     *
     * @param count   the number of requests to wait for
     * @param timeout how long to wait; a duration longer than a {@code long} of nanoseconds (about 292 years) waits as long as that, and a
     *                negative one does not wait
     * @return the requests received, at least {@code count}
     * @throws AssertionError when the time runs out, with a list of what arrived
     */
    public List<RecordedRequest> awaitRequests(int count, Duration timeout) {
        long remaining = saturatedNanos(timeout);
        lock.lock();
        try {
            while (requests.size() < count) {
                if (remaining <= 0) {
                    throw new AssertionError("expected " + count + " request(s) within " + timeout + " but "
                            + (requests.isEmpty() ? "none" : requests.size()) + " arrived" + describe(requests));
                }
                remaining = arrived.awaitNanos(remaining);
            }
            return List.copyOf(requests);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for " + count + " request(s)", e);
        } finally {
            lock.unlock();
        }
    }

    private static long saturatedNanos(Duration timeout) {
        if (timeout.isNegative()) {
            return 0;
        }
        try {
            return timeout.toNanos();
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Forgets the rules and the recorded requests and interrupts the reply functions that are running, then waits up to five seconds for
     * them to end. A reply that was cut off is dropped, also when its function ignores the interrupt; a reply that races the reset, and
     * is already being written, may still reach the old connection. The port stays.
     */
    public void reset() {
        List<Thread> cutOff;
        lock.lock();
        try {
            generation++;
            rules.clear();
            requests.clear();
            cutOff = otherHandlers();
        } finally {
            lock.unlock();
        }
        interruptAndJoin(cutOff);
    }

    /**
     * Closes the listener, so that the next connection is refused. The recorded requests stay readable. {@link #close()} does the rest.
     */
    public void stop() {
        lock.lock();
        try {
            if (stopped) {
                return;
            }
            stopped = true;
        } finally {
            lock.unlock();
        }
        http.stop(0);
    }

    /**
     * Stops the server and ends its threads, interrupting the reply functions that are running. Closing a closed server does nothing.
     */
    @Override
    public void close() {
        List<Thread> cutOff;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            generation++;
            cutOff = otherHandlers();
        } finally {
            lock.unlock();
        }
        stop();
        interruptAndJoin(cutOff);
        executor.shutdownNow();
        try {
            executor.awaitTermination(JOIN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void handle(HttpExchange exchange) {
        Thread self = Thread.currentThread();
        long mine;
        lock.lock();
        try {
            mine = generation;
            running.add(self);
        } finally {
            lock.unlock();
        }
        try (exchange) {
            serve(exchange, mine);
        } catch (IOException | InterruptedException e) {
            // the client went away, or a reset or close cut this request off: there is nobody to answer
        } finally {
            lock.lock();
            try {
                running.remove(self);
            } finally {
                lock.unlock();
            }
        }
    }

    private void serve(HttpExchange exchange, long mine) throws IOException, InterruptedException {
        byte[] body = exchange.getRequestBody().readAllBytes();
        RequestParser.Operation operation = RequestParser.Operation.parse(mapper, body);
        RecordedRequest request;
        ReplyFunction answer;
        lock.lock();
        try {
            if (mine != generation) {
                return;
            }
            request = RequestParser.record(requests.size(), exchange, body, operation);
            requests.add(request);
            arrived.signalAll();
            answer = servedPaths.contains(request.path()) ? select(request) : null;
        } finally {
            lock.unlock();
        }
        Reply reply;
        if (!servedPaths.contains(request.path())) {
            reply = text(404, "no GraphQL endpoint at " + request.path());
        } else if (answer == null) {
            reply = text(500, "no stub matched: " + request.method() + " " + request.path() + " " + label(request));
        } else {
            reply = run(answer, request);
        }
        while (reply instanceof Reply.Delayed delayed) {
            Thread.sleep(delayed.delay());
            reply = delayed.then();
        }
        if (isCurrent(mine)) {
            writeReply(exchange, reply);
        }
    }

    // A reply that cannot be written is a mistake of the test, so it gets an answer that names it. Once the headers are out there is no
    // status left to change, so the exchange is closed and the client sees a connection that ends early.
    static void writeReply(HttpExchange exchange, Reply reply) throws IOException {
        try {
            ReplyWriter.write(exchange, reply);
        } catch (RuntimeException | Error e) {
            if (exchange.getResponseCode() == -1) {
                exchange.getResponseHeaders().clear();
                ReplyWriter.write(exchange, text(500, "the reply could not be written: " + e));
            } else {
                exchange.close();
            }
        }
    }

    // called with the lock held: the later rule wins, and a rule that has no reply left is skipped
    private @Nullable ReplyFunction select(RecordedRequest request) {
        for (int i = rules.size() - 1; i >= 0; i--) {
            Rule rule = rules.get(i);
            boolean matches;
            try {
                matches = rule.matcher().matches(request);
            } catch (RuntimeException | Error e) {
                // a matcher is test code and may fail on a request of an unexpected shape: say so, instead of dropping the connection
                String message = "the matcher failed: " + e;
                return ignored -> text(500, message);
            }
            if (matches) {
                ReplyFunction function = rule.source().next();
                if (function != null) {
                    return function;
                }
            }
        }
        return null;
    }

    private static Reply run(ReplyFunction function, RecordedRequest request) throws InterruptedException {
        try {
            Reply reply = function.reply(request);
            return reply != null ? reply : text(500, "the reply function returned null");
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception | Error e) {
            return text(500, "the reply function failed: " + e);
        }
    }

    private static Reply.Response text(int status, String message) {
        return Reply.status(status).withContentType("text/plain; charset=utf-8").withBody(message);
    }

    private static String label(RecordedRequest request) {
        return request.operationName() != null ? request.operationName() : "(anonymous)";
    }

    private static String describe(List<RecordedRequest> received) {
        StringBuilder out = new StringBuilder();
        for (RecordedRequest request : received) {
            out.append("\n  #").append(request.sequence()).append(' ').append(request.method()).append(' ').append(request.path())
                    .append(' ').append(label(request));
        }
        return out.toString();
    }

    private boolean isCurrent(long mine) {
        lock.lock();
        try {
            return mine == generation;
        } finally {
            lock.unlock();
        }
    }

    // called with the lock held
    private List<Thread> otherHandlers() {
        List<Thread> others = new ArrayList<>(running);
        others.remove(Thread.currentThread());
        return others;
    }

    private static void interruptAndJoin(List<Thread> handlers) {
        handlers.forEach(Thread::interrupt);
        long deadline = System.nanoTime() + JOIN_TIMEOUT.toNanos();
        try {
            for (Thread handler : handlers) {
                handler.join(Duration.ofNanos(Math.max(1, deadline - System.nanoTime())));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void addRule(RequestMatcher matcher, Source source) {
        lock.lock();
        try {
            rules.add(new Rule(matcher, source));
        } finally {
            lock.unlock();
        }
    }

    /** Hands out the reply function of a rule, or {@code null} when the rule has none left. Called with the lock held. */
    @FunctionalInterface
    private interface Source {

        @Nullable ReplyFunction next();
    }

    private record Rule(RequestMatcher matcher, Source source) {
    }

    private final class Rules implements Stubbing {

        private final RequestMatcher matcher;

        private Rules(RequestMatcher matcher) {
            this.matcher = matcher;
        }

        @Override
        public GraphQLStubServer thenReply(Reply reply) {
            Objects.requireNonNull(reply, "reply");
            return thenAnswer(request -> reply);
        }

        @Override
        public GraphQLStubServer thenReplyInOrder(Reply first, Reply... more) {
            Deque<Reply> queue = new ArrayDeque<>();
            queue.add(Objects.requireNonNull(first, "first"));
            for (Reply reply : more) {
                queue.add(Objects.requireNonNull(reply, "more"));
            }
            addRule(matcher, () -> {
                Reply next = queue.poll();
                return next == null ? null : request -> next;
            });
            return GraphQLStubServer.this;
        }

        @Override
        public GraphQLStubServer thenAnswer(ReplyFunction function) {
            Objects.requireNonNull(function, "function");
            addRule(matcher, () -> function);
            return GraphQLStubServer.this;
        }

        @Override
        public GraphQLStubServer thenData(String dataJson) {
            return thenReply(Reply.data(dataJson));
        }
    }

    /** The second step of a rule: what answers the requests that the matcher accepts. */
    public interface Stubbing {

        /**
         * Answers every matching request with {@code reply}.
         *
         * @param reply the reply
         * @return the server
         */
        GraphQLStubServer thenReply(Reply reply);

        /**
         * Answers each matching request with the next reply of the list, in order. When the list is used up the rule is skipped, so
         * the request goes to an earlier rule or gets the {@code 500} of a request that no rule answers.
         *
         * @param first the first reply
         * @param more  the replies after it
         * @return the server
         */
        GraphQLStubServer thenReplyInOrder(Reply first, Reply... more);

        /**
         * Answers every matching request with the result of {@code function}, which runs on a virtual thread and may block.
         *
         * @param function the function
         * @return the server
         */
        GraphQLStubServer thenAnswer(ReplyFunction function);

        /**
         * Answers every matching request with {@link Reply#data(String)}.
         *
         * @param dataJson the JSON text of the {@code data} member
         * @return the server
         */
        GraphQLStubServer thenData(String dataJson);
    }

    /** Builds a {@link GraphQLStubServer}. */
    public static final class Builder {

        private final Set<String> routes = new LinkedHashSet<>();
        private @Nullable String endpointPath;
        private @Nullable JsonMapper mapper;
        private InetAddress host = InetAddress.getLoopbackAddress();

        private Builder() {
        }

        // a served path is what the JDK parser hands to the handler, as the client sent it, and what getEndpoint() puts after the base URI:
        // a single leading slash, no "//" (the parser reads it as an authority, or rejects it), no query or fragment, and US-ASCII legal
        // URI characters only: a client sends any other character as percent escapes, so a path that holds one could never match
        private static String checked(String path) {
            Objects.requireNonNull(path, "path");
            if (!path.startsWith("/") || path.contains("//") || path.contains("?") || path.contains("#") || !isRawUriPath(path)) {
                throw new IllegalArgumentException("a path is a legal URI path that starts with a single / and has no //, query or "
                        + "fragment, got \"" + path + "\"");
            }
            if (!StandardCharsets.US_ASCII.newEncoder().canEncode(path)) {
                throw new IllegalArgumentException("a path is US-ASCII only, because a client sends any other character as percent "
                        + "escapes: write \"/gr%C3%BC\" and not \"/gr\u00fc\", got \"" + path + "\"");
            }
            return path;
        }

        // a path that is legal and that the URI parser keeps as written, which is how the JDK hands it to the handler
        private static boolean isRawUriPath(String path) {
            try {
                return path.equals(new URI(path).getRawPath());
            } catch (URISyntaxException e) {
                return false;
            }
        }

        /**
         * Sets the path of the GraphQL endpoint. It is required.
         *
         * @param path the exact path, starting with a single {@code /}, with no {@code //}, query or fragment, and US-ASCII only: write
         *             another character as the percent escapes that a client sends, such as {@code /gr%C3%BC}
         * @return this builder
         * @throws IllegalArgumentException when the path is not a legal URI path of that form
         */
        public Builder endpoint(String path) {
            endpointPath = checked(path);
            return this;
        }

        /**
         * Serves one more exact path, such as an authentication or a health endpoint. Rules apply to it as to the endpoint.
         *
         * @param path the exact path, as for {@link #endpoint(String)}
         * @return this builder
         * @throws IllegalArgumentException when the path is not a legal URI path of that form
         */
        public Builder route(String path) {
            routes.add(checked(path));
            return this;
        }

        /**
         * Sets the mapper that reads request bodies. The default is the mapper that Micronaut finds on the class path.
         *
         * @param mapper the mapper
         * @return this builder
         */
        public Builder jsonMapper(JsonMapper mapper) {
            this.mapper = Objects.requireNonNull(mapper, "mapper");
            return this;
        }

        /**
         * Sets the address to bind. The default is the loopback address. The URIs of the server name this address, in brackets for an
         * IPv6 literal and without its scope id; a wildcard address is bound and the URIs name the loopback address.
         *
         * @param address the address
         * @return this builder
         */
        public Builder host(InetAddress address) {
            this.host = Objects.requireNonNull(address, "address");
            return this;
        }

        /**
         * Starts the server.
         *
         * @return the started server
         * @throws IllegalStateException when no endpoint was set
         */
        public GraphQLStubServer build() {
            if (endpointPath == null) {
                throw new IllegalStateException("the endpoint path is required: call endpoint(path)");
            }
            Set<String> paths = new LinkedHashSet<>(routes);
            paths.add(endpointPath);
            return new GraphQLStubServer(endpointPath, paths, mapper != null ? mapper : JsonText.defaultMapper(), host);
        }
    }
}

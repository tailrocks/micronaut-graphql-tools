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
package io.micronaut.graphql.tools.client.testing.junit;

import io.micronaut.core.annotation.Experimental;
import io.micronaut.graphql.tools.client.testing.GraphQLStubServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.support.TypeBasedParameterResolver;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts a {@link GraphQLStubServer} for JUnit 5 tests and injects it as a parameter of a test or lifecycle method.
 *
 * <p>Register it on a {@code static} field to get one server for the class, which is reset after each test:</p>
 *
 * <pre>{@code
 * @RegisterExtension
 * static final GraphQLStubExtension stub = GraphQLStubExtension.forEndpoint("/graphql");
 *
 * @Test
 * void sendsTheHeader(GraphQLStubServer server) {
 *     server.replyWith(Reply.data("{}"));
 * }
 * }</pre>
 *
 * <p>Register it on an instance field, or with {@code @ExtendWith(GraphQLStubExtension.class)}, to get a new server for each test
 * on a new port, closed after the test. That scope is safe under parallel execution. A server that a class shares is not safe under
 * parallel execution: its tests would see the requests and rules of each other, and each {@link GraphQLStubServer#reset()} would cut off
 * the replies of the others.</p>
 *
 * <p>The shared server is reset after each test, not before it, and its callbacks run before the {@code @BeforeAll} methods of the
 * class. So a rule that a {@code @BeforeAll} method sets answers the first test only and does not survive it: set the stubs in
 * {@code @BeforeEach}, or in the test.</p>
 *
 * <p>A server for each test needs the default per-method lifecycle of the test class. Under
 * {@code @TestInstance(Lifecycle.PER_CLASS)} JUnit creates the instance before the class callbacks, so an instance field that is
 * registered with {@code forEndpoint} behaves as a {@code static} one: the class shares one server, reset after each test, and closes
 * it after the class. Use {@code @ExtendWith(GraphQLStubExtension.class)}, or the default lifecycle, for a server for each test.</p>
 *
 * <p>The extension is built and tested against JUnit Jupiter 6.1, the version that the Micronaut platform of this build manages.
 * It uses the API of JUnit's {@code TypeBasedParameterResolver} and the extension callbacks, and no other version is claimed.</p>
 */
@Experimental
public final class GraphQLStubExtension extends TypeBasedParameterResolver<GraphQLStubServer>
        implements BeforeAllCallback, AfterAllCallback, BeforeEachCallback, AfterEachCallback {

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(GraphQLStubExtension.class);

    private final String endpointPath;
    private final boolean sharedByClass;
    private final AtomicReference<@Nullable GraphQLStubServer> current = new AtomicReference<>();

    /** Creates the extension for {@code @ExtendWith}: the endpoint is {@code /graphql} and each test gets its own server. */
    public GraphQLStubExtension() {
        this("/graphql", false);
    }

    private GraphQLStubExtension(String endpointPath, boolean sharedByClass) {
        this.endpointPath = Objects.requireNonNull(endpointPath, "endpointPath");
        this.sharedByClass = sharedByClass;
    }

    /**
     * Creates the extension for a field with {@code @RegisterExtension}. On a {@code static} field the server is shared by the class;
     * on an instance field each test gets its own, unless the class has the {@code PER_CLASS} lifecycle, which shares one server too.
     *
     * @param endpointPath the path of the GraphQL endpoint, starting with {@code /}
     * @return the extension
     */
    public static GraphQLStubExtension forEndpoint(String endpointPath) {
        return new GraphQLStubExtension(endpointPath, true);
    }

    /**
     * Returns the server of the running test or class. Use the parameter injection instead under parallel execution, where this
     * extension has one handle for all running tests.
     *
     * @return the server
     * @throws IllegalStateException outside a test: before the first test starts and after the last one ended, when the server is closed
     */
    public GraphQLStubServer getServer() {
        GraphQLStubServer server = current.get();
        if (server == null) {
            throw new IllegalStateException("no stub server is running: getServer() is available while a test of the class runs");
        }
        return server;
    }

    @Override
    public void beforeAll(ExtensionContext context) {
        // Under the default per-method lifecycle an instance field is registered after beforeAll, so a callback here means a static field,
        // or an instance field of a PER_CLASS class: both share one server. The annotation gives each test a server of its own, so it
        // ignores this callback.
        ExtensionContext.Store store = context.getStore(NAMESPACE);
        if (sharedByClass && store.get(this, GraphQLStubServer.class) == null) {
            GraphQLStubServer server = GraphQLStubServer.start(endpointPath);
            store.put(this, server);
            current.set(server);
        }
    }

    @Override
    public void afterAll(ExtensionContext context) {
        // the context that started the server closes it: a nested class finds it in its parent and removes nothing
        GraphQLStubServer owned = context.getStore(NAMESPACE).remove(this, GraphQLStubServer.class);
        if (owned != null) {
            current.compareAndSet(owned, null);
            owned.close();
        }
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        ExtensionContext.Store store = context.getStore(NAMESPACE);
        GraphQLStubServer shared = store.get(this, GraphQLStubServer.class);
        if (shared != null) {
            current.set(shared);
            return;
        }
        GraphQLStubServer server = GraphQLStubServer.start(endpointPath);
        store.put(this, server);
        current.set(server);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        ExtensionContext.Store store = context.getStore(NAMESPACE);
        GraphQLStubServer owned = store.remove(this, GraphQLStubServer.class);
        if (owned != null) {
            current.compareAndSet(owned, null);
            owned.close();
            return;
        }
        GraphQLStubServer shared = store.get(this, GraphQLStubServer.class);
        if (shared != null) {
            shared.reset();
        }
    }

    @Override
    public GraphQLStubServer resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        GraphQLStubServer server = extensionContext.getStore(NAMESPACE).get(this, GraphQLStubServer.class);
        if (server == null) {
            throw new ParameterResolutionException("no stub server is running: a GraphQLStubServer parameter is available in test and "
                    + "lifecycle methods, but not in a constructor of a class with a server for each test");
        }
        return server;
    }
}

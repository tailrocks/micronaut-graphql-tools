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
package example.transport;

import example.client.RequestRecorder;
import example.codegen.legacy.model.AllBooksQuery;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The cookies of the library on the JDK HTTP transport: the library's cookie jar is the only store, so a session replays the cookie that a
 * response set once, and a client without a session replays none. The server sets the cookie through the {@code X-Test-Set-Cookie}
 * response filter of {@link example.client.LegacyEnvelopeTest}. Runs only when the task selects the JDK transport (serdeTestJdk, nativeSerdeJdkTest). It is not a guide example, so it lives outside {@code example.client}; it
 * runs in the Java and Kotlin suites because each builds its own native image with the reflection metadata of the JDK transport.
 */
@MicronautTest
class JdkTransportCookiesTest {

    private static final String SET_COOKIE = "sid=a; Path=/";

    @Inject
    @GraphQLClient("/")
    GraphQLHttpClient http;

    @Inject
    RequestRecorder recorder;

    @BeforeEach
    void onlyOnTheJdkTransport() {
        assumeTrue("jdk".equals(System.getProperty("graphql.test.http-client")), "the JDK HTTP transport is selected by the task");
    }

    @Test
    void aSessionSendsTheCookieThatAResponseSetExactlyOnce() {
        GraphQLSession session = http.newSession();
        AllBooksQuery operation = AllBooksQuery.builder().build();

        session.executeBlocking(operation, request -> request.header("X-Test-Set-Cookie", SET_COOKIE));
        session.executeBlocking(operation);
        assertEquals(List.of("sid=a"), recorder.headers("Cookie"));

        session.executeBlocking(operation);
        assertEquals(List.of("sid=a"), recorder.headers("Cookie"));
    }

    @Test
    void aClientWithoutASessionSendsNoCookieAfterTheServerSetOne() {
        AllBooksQuery operation = AllBooksQuery.builder().build();

        http.executeBlocking(operation, request -> request.header("X-Test-Set-Cookie", SET_COOKIE));
        http.executeBlocking(operation);
        assertEquals(List.of(), recorder.headers("Cookie"));
    }

}

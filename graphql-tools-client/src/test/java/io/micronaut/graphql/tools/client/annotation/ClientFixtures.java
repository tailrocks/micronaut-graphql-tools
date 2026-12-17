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
package io.micronaut.graphql.tools.client.annotation;

import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.graphql.tools.client.internal.GraphQLOperationMetadata;

/** Client interfaces, configuration and injection points that the annotation tests use. */
public final class ClientFixtures {

    private ClientFixtures() {
    }

    /** A client configuration class that the full client names with its configuration attribute. */
    public static class CustomConfiguration extends HttpClientConfiguration {
        @Override
        public ConnectionPoolConfiguration getConnectionPoolConfiguration() {
            return null;
        }
    }

    /** A client with an id and one inline operation. */
    @GraphQLClient("books")
    public interface ValueClient {

        @GraphQLOperation("query { books { id } }")
        String books();
    }

    /** A client that sets every attribute of the client annotation. */
    @GraphQLClient(id = "authors", endpoint = "/api/graphql", webSocketEndpoint = "/api/ws", schema = "library", failOnErrorStatus = true,
            configuration = CustomConfiguration.class)
    public interface FullClient {

        @GraphQLOperation(value = "query($id: ID!) { author(id: $id) { name } }", name = "author", method = GraphQLOperation.Method.GET)
        String author(@GraphQLVariable("id") String authorId);

        @GraphQLOperation
        String plain(String id);

        @GraphQLOperation("mutation { touch }")
        @GraphQLOperationMetadata(document = "mutation Touch { touch }", operationName = "Touch", operationType = "mutation")
        String touch();
    }

    /** A client with no annotation attributes. */
    @GraphQLClient
    public interface BareClient {
    }

    /** A class that carries the client annotation on a field and on a parameter. */
    public static class InjectionPoints {

        @GraphQLClient("inline")
        public Object field;

        public void accept(@GraphQLClient("param") Object client) {
        }
    }
}

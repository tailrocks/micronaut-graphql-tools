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
package io.micronaut.graphql.tools.client.declarative;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.graphql.tools.client.internal.GraphQLOperationMetadata;
import io.micronaut.http.annotation.Header;

import java.util.Map;

/**
 * A declarative client that names the same headers in several places, against the echo server.
 */
@GraphQLClient(id = "decl", endpoint = "/echo/graphql")
@Header(name = "x-key", value = "client")
@Header(name = "X-Twice", value = "client-first")
@Header(name = "X-Twice", value = "client-second")
public interface HeaderClient extends HeaderParent {

    String ECHO = "query Echo($count: Int) { echo }";

    @GraphQLOperation(ECHO)
    @GraphQLOperationMetadata(document = ECHO, operationName = "Echo", variables = {"count"}, payload = "field")
    Map<String, Object> fromClient(int count);

    @GraphQLOperation(ECHO)
    @GraphQLOperationMetadata(document = ECHO, operationName = "Echo", variables = {"count"}, payload = "field")
    @Header(name = "X-KEY", value = "method")
    @Header(name = "x-twice", value = "method-first")
    @Header(name = "X-Twice", value = "method-second")
    Map<String, Object> fromMethod(int count);

    @GraphQLOperation(ECHO)
    @GraphQLOperationMetadata(document = ECHO, operationName = "Echo", variables = {"count"}, payload = "field")
    @Header(name = "X-Key", value = "method")
    Map<String, Object> fromParameter(int count, @Nullable @Header("X-KEY") String key);

    @GraphQLOperation(ECHO)
    @GraphQLOperationMetadata(document = ECHO, operationName = "Echo", variables = {"count"}, payload = "field")
    Map<String, Object> fromParameters(int count, @Nullable @Header("X-Key") String first, @Nullable @Header("x-key") String second);
}

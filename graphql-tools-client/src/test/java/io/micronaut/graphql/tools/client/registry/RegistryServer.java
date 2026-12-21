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
package io.micronaut.graphql.tools.client.registry;

import io.micronaut.context.annotation.Requires;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * A GraphQL server that answers on every path and records what it saw, ahead of the routes of the other specs. A path that ends with
 * {@code /failing} answers {@code 503} with GraphQL errors, and one that ends with {@code /slow} answers after five seconds. It exists only where a spec of the registry switches it on.
 */
@Requires(property = "registry.server", value = "true")
@ServerFilter("/**")
public class RegistryServer {

    /**
     * One request that the server saw.
     *
     * @param path the path of the request
     * @param shop the value of the {@code X-Shop} header, or null
     */
    public record Seen(String path, String shop) {
    }

    private final List<Seen> seen = new ArrayList<>();

    @RequestFilter
    public synchronized Publisher<HttpResponse<String>> answer(HttpRequest<?> request) {
        seen.add(new Seen(request.getPath(), request.getHeaders().get("X-Shop")));
        MediaType type = MediaType.of("application/graphql-response+json");
        if (request.getPath().endsWith("/failing")) {
            return Mono.just(HttpResponse.<String>status(HttpStatus.SERVICE_UNAVAILABLE).body("{\"errors\":[{\"message\":\"overloaded\"}]}")
                    .contentType(type));
        }
        Mono<HttpResponse<String>> ok = Mono.just(HttpResponse.ok("{\"data\":{\"a\":1}}").contentType(type));
        return request.getPath().endsWith("/slow") ? ok.delayElement(Duration.ofSeconds(5)) : ok;
    }

    /**
     * @return the last request
     */
    public synchronized Seen last() {
        return seen.get(seen.size() - 1);
    }

    /**
     * @return how many requests the server saw
     */
    public synchronized int count() {
        return seen.size();
    }
}

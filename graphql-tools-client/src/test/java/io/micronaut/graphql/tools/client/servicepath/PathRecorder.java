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
package io.micronaut.graphql.tools.client.servicepath;

import io.micronaut.context.annotation.Requires;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;

import java.util.ArrayList;
import java.util.List;

/**
 * A GraphQL server that answers on every path and records the path of each request, ahead of the routes of the other specs. It exists
 * only where the specs of the service URL path switch it on.
 */
@Requires(property = "service-path.recorder", value = "true")
@ServerFilter("/**")
public class PathRecorder {

    private final List<String> paths = new ArrayList<>();
    private String lastCookie;

    @RequestFilter
    public synchronized HttpResponse<String> record(HttpRequest<?> request) {
        paths.add(request.getPath());
        lastCookie = request.getHeaders().get("Cookie");
        return HttpResponse.ok("{\"data\":{\"a\":1}}").contentType(MediaType.of("application/graphql-response+json"));
    }

    /**
     * @return the path of the last request
     */
    public synchronized String lastPath() {
        return paths.get(paths.size() - 1);
    }

    /**
     * @return the Cookie header of the last request, or null
     */
    public synchronized String lastCookie() {
        return lastCookie;
    }
}

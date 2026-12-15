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
package example;

import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Starts the application on a free port and prints the status and the body of a GET route and of the GraphQL endpoint. */
public final class Check {

    private Check() {
    }

    public static void main(String[] args) throws Exception {
        try (ApplicationContext context = ApplicationContext.run(EmbeddedServer.class, Map.<String, Object>of("micronaut.server.port", -1)).getApplicationContext()) {
            int port = context.getBean(EmbeddedServer.class).getPort();
            HttpClient client = HttpClient.newHttpClient();
            String query = URLEncoder.encode("{ ping }", StandardCharsets.UTF_8);
            print(client, HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/hello")).GET().build());
            print(client, HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/graphql?query=" + query)).GET().build());
            print(client, HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/graphql"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ ping }\"}")).build());
        } catch (Exception | Error e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void print(HttpClient client, HttpRequest request) throws Exception {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        System.out.println("RESPONSE " + request.method() + " " + request.uri().getPath() + " " + response.statusCode() + " " + response.body());
    }
}

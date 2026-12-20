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
package example.app;

// tag::caller[]
import example.books.FindBookQuery;
import example.books.type.Genre;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;

final class BookCaller {

    private BookCaller() {
    }

    static FindBookQuery.Data find(GraphQLHttpClient http, String id) {
        return http.executeBlocking(FindBookQuery.builder().id(id).genre(Genre.FANTASY).build()).dataOrThrow();
    }
}
// end::caller[]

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
package example.library;

import example.generated.resolver.BookQueryResolver;
import example.generated.resolver.GraphQLGeneratedBindingsIndex;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.generated.GraphQLGeneratedBindings;
import jakarta.inject.Singleton;

import java.util.List;

/** Test-only same-schema candidate with a wrong JVM signature; the ordinary resolver must be used. */
@Singleton
@Replaces(GraphQLGeneratedBindings.class)
@Requires(property = "test.generated-bindings.signature-mismatch", value = "true")
final class MismatchedSignatureGeneratedBindings implements GraphQLGeneratedBindings {

    @Override
    public String getSchemaSha256() {
        return new GraphQLGeneratedBindingsIndex().getSchemaSha256();
    }

    @Override
    public void register(Registrar registrar) {
        registrar.root("Query.book", BookQueryResolver.class, "book", List.of(Integer.class), List.of("ARGUMENT:id"),
                "schema.graphqls:1:1",
                (resolver, environment, arguments) -> {
                    throw new AssertionError("The generated candidate with the wrong JVM signature was invoked.");
                });
    }
}

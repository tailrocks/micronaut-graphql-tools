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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.context.annotation.EachBean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Secondary;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import jakarta.inject.Singleton;

/**
 * Makes the {@link GraphQLHttpClient} of each client that {@code micronaut.graphql.tools.client.clients.<name>} configures: a bean
 * with the qualifier {@code @Named("<name>")}, which is the client that the registry holds for the key, so a configured client and a
 * call of the registry for the same key are one instance. The bean is created when it is first injected, and a {@code Provider} or a
 * {@code BeanProvider} resolves it like any other bean. It is {@link Secondary}, so a plain injection point of
 * {@code GraphQLHttpClient} still resolves to the client of {@code @GraphQLClient} and is not ambiguous.
 */
@Internal
@Factory
final class NamedGraphQLHttpClients {

    @EachBean(NamedClientConfiguration.class)
    @Singleton
    @Secondary
    GraphQLHttpClient namedClient(NamedClientConfiguration configuration, DefaultGraphQLHttpClients registry) {
        return registry.client(configuration.key());
    }
}

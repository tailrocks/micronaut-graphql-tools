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

import io.micronaut.context.BeanProvider;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Provider;
import jakarta.inject.Singleton;

/**
 * The injection points of the specs of the named clients, one bean for each shape so that a spec creates only the shape it tests.
 */
public final class Injections {

    private Injections() {
    }

    /** A named client injected as itself. */
    @Singleton
    public static class Direct {
        @Inject
        @Named("shop-a")
        public GraphQLHttpClient client;
    }

    /** A named client behind a {@link Provider}. */
    @Singleton
    public static class Lazy {
        @Inject
        @Named("shop-a")
        public Provider<GraphQLHttpClient> provider;
    }

    /** A named client behind a {@link BeanProvider}. */
    @Singleton
    public static class Beans {
        @Inject
        @Named("shop-a")
        public BeanProvider<GraphQLHttpClient> provider;
    }

    /** The clients that differ in {@code fail-on-error-status}. */
    @Singleton
    public static class Statuses {
        @Inject
        @Named("shop-strict")
        public GraphQLHttpClient strict;

        @Inject
        @Named("shop-lenient")
        public GraphQLHttpClient lenient;
    }

    /** A named client whose target is a URL. */
    @Singleton
    public static class Urls {
        @Inject
        @Named("tenant-url")
        public GraphQLHttpClient client;
    }

    /** Two injection points of {@code @GraphQLClient}, which each get a client of their own. */
    @Singleton
    public static class Annotated {
        @Inject
        @GraphQLClient("shop-a")
        public GraphQLHttpClient first;

        @Inject
        @GraphQLClient("shop-a")
        public GraphQLHttpClient second;
    }

    /** An injection point of {@code @GraphQLClient} for a service id that no configuration knows. */
    @Singleton
    public static class Unknown {
        @Inject
        @GraphQLClient("nowhere")
        public GraphQLHttpClient client;
    }

    /** An injection point that names neither {@code @GraphQLClient} nor a configured client. */
    @Singleton
    public static class Unqualified {
        @Inject
        public GraphQLHttpClient client;
    }

    /** A lazily resolved client with no annotation. */
    @Singleton
    public static class UnqualifiedProvider {
        @Inject
        public Provider<GraphQLHttpClient> provider;
    }

    /** A lazily resolved client with no annotation, behind the Micronaut provider. */
    @Singleton
    public static class UnqualifiedBeans {
        @Inject
        public BeanProvider<GraphQLHttpClient> provider;
    }
}

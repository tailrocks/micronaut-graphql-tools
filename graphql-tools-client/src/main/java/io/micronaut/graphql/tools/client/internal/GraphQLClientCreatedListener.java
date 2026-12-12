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

import io.micronaut.aop.Introduced;
import io.micronaut.context.BeanContext;
import io.micronaut.context.event.BeanCreatedEvent;
import io.micronaut.context.event.BeanCreatedEventListener;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.inject.BeanDefinition;
import jakarta.inject.Singleton;

/**
 * Checks a declarative {@link GraphQLClient} when its bean is created, so that a service whose URL has a path fails at creation, as an
 * injected client does, and not at the first call of a method, when the operation plans are built.
 */
@Internal
@Singleton
public final class GraphQLClientCreatedListener implements BeanCreatedEventListener<Introduced> {

    // the listener sees the creation of every introduction proxy (declarative clients of any kind), so it looks ServiceEndpoints up only for a GraphQL client
    private final BeanContext beanContext;

    GraphQLClientCreatedListener(BeanContext beanContext) {
        this.beanContext = beanContext;
    }

    @Override
    public Introduced onCreated(BeanCreatedEvent<Introduced> event) {
        BeanDefinition<Introduced> definition = event.getBeanDefinition();
        if (definition.hasAnnotation(GraphQLClient.class)) {
            beanContext.getBean(ServiceEndpoints.class).requireServiceUrls(definition.getAnnotationMetadata());
        }
        return event.getBean();
    }
}

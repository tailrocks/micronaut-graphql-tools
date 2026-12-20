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
package io.micronaut.graphql.tools.internal.execution.persisted;

import io.micronaut.context.BeanContext;
import io.micronaut.context.event.ApplicationEventListener;
import io.micronaut.context.event.StartupEvent;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.config.PersistedQueryMode;
import io.micronaut.graphql.tools.internal.RequiresLibraryGraphQL;
import io.micronaut.graphql.tools.internal.execution.ExecutionContextAvailability;
import jakarta.inject.Singleton;

/**
 * Fails the startup when a persisted-query mode is on and the invocation that serves the transport is not the library's: only the
 * library's invocation applies the mode, so with an application invocation an {@code allow-list} would run every document. It runs
 * whatever {@code micronaut.graphql.tools.eager-init} says, because a refusal that depends on a setting for the binding is not one.
 */
@Internal
@Singleton
@RequiresLibraryGraphQL
final class PersistedQueriesStartupCheck implements ApplicationEventListener<StartupEvent> {

    private final PersistedQueryMode mode;
    private final BeanContext beanContext;

    PersistedQueriesStartupCheck(GraphQLToolsConfiguration configuration, BeanContext beanContext) {
        this.mode = configuration.getPersistedQueries().getMode();
        this.beanContext = beanContext;
    }

    @Override
    public void onApplicationEvent(StartupEvent event) {
        if (mode != PersistedQueryMode.OFF) {
            ExecutionContextAvailability.requireLibraryInvocation(beanContext,
                    GraphQLToolsConfiguration.PERSISTED_QUERIES_MODE + " is '" + (mode == PersistedQueryMode.APQ ? "apq" : "allow-list") + "'",
                    "only the library's invocation applies persisted queries, so the application's invocation would run "
                            + (mode == PersistedQueryMode.APQ ? "every hash without a query as an empty query"
                            : "every document, which is what an allow-list must not do"));
        }
    }

}

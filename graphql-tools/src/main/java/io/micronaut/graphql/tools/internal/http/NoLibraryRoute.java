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
package io.micronaut.graphql.tools.internal.http;

import io.micronaut.configuration.graphql.GraphQLController;
import io.micronaut.configuration.graphql.RequiresGraphQL;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.http.annotation.Controller;

/**
 * Stands in for the controller of {@code micronaut-graphql} while the library serves no route
 * ({@code micronaut.graphql.tools.http.enabled} is {@code false}). That controller is replaced only while the bean that
 * replaces it exists, and {@link LibraryGraphQLController} is that bean: without this class the controller of
 * {@code micronaut-graphql} would come back at {@code graphql.path}, next to the application's own.
 *
 * <p>It is a controller, not a plain bean, because a replacing bean that is not a controller leaves the routes of the
 * replaced controller registered (the router replaces among the controllers it finds). It declares no route.</p>
 */
@Internal
@Controller
@RequiresGraphQL
@Requires(property = GraphQLToolsConfiguration.HTTP_ENABLED, value = StringUtils.FALSE)
@Replaces(GraphQLController.class)
public final class NoLibraryRoute {
}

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
package io.micronaut.graphql.tools.upload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the route that accepts {@code multipart/form-data} GraphQL requests, the one the upload module registers at
 * {@code graphql.path}. A server filter that must treat uploads differently, for example to check the {@code Origin} of a
 * request that a form of another site can send, asks the matched route:
 *
 * <pre>{@code
 * RouteAttributes.getRouteMatch(request)
 *         .map(route -> route.getAnnotationMetadata().hasAnnotation(GraphQLUploadRoute.class))
 *         .orElse(false)
 * }</pre>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface GraphQLUploadRoute {
}

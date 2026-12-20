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
package io.micronaut.graphql.tools.opentelemetry.internal;

import graphql.GraphQLContext;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.opentelemetry.GraphQLServerRequest;

/**
 * What the request instrumenter sees of a request: the context, and the operation, which is known once the operation is reached.
 */
@Internal
final class OperationRequest implements GraphQLServerRequest {

    private final GraphQLContext context;
    private volatile String name;
    private volatile String type;

    OperationRequest(GraphQLContext context) {
        this.context = context;
    }

    @Override
    public GraphQLContext getContext() {
        return context;
    }

    @Override
    @Nullable
    public String getOperationName() {
        return name;
    }

    @Override
    @Nullable
    public String getOperationType() {
        return type;
    }

    void operation(@Nullable String name, @Nullable String type) {
        this.name = name;
        this.type = type;
    }

}

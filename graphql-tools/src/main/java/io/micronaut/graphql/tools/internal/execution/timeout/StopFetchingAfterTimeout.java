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
package io.micronaut.graphql.tools.internal.execution.timeout;

import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters;
import graphql.schema.DataFetcher;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;

/**
 * Calls no data fetcher of an operation that a timeout has ended. The resolvers of the library check that themselves; a
 * hand-written {@code DataFetcher} and a property getter do not, and graphql-java goes on to them when a late field completes
 * after the client was answered. Installed only when a timeout of the operation is configured.
 */
@Internal
public final class StopFetchingAfterTimeout extends SimplePerformantInstrumentation {

    private static final DataFetcher<?> NOTHING = environment -> null;

    @Override
    public DataFetcher<?> instrumentDataFetcher(DataFetcher<?> dataFetcher, InstrumentationFieldFetchParameters parameters,
                                                InstrumentationState state) {
        ExecutionState execution = ExecutionState.of(parameters.getExecutionContext().getGraphQLContext());
        return execution != null && execution.isTimedOut() ? NOTHING : dataFetcher;
    }
}

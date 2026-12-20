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

import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestObserver;
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestOutcome;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A client observer that records the end of each call.
 */
@Singleton
@Requires(property = "registry.observer", value = "true")
public final class RecordingObserver implements ClientRequestObserver {

    private final List<String> ended = new CopyOnWriteArrayList<>();

    @Override
    public Object start(@Nullable String operationName, OperationType operationType) {
        return operationName;
    }

    @Override
    public void end(Object token, @Nullable String operationName, OperationType operationType, ClientRequestOutcome outcome) {
        ended.add(operationType + " " + operationName + " " + outcome);
    }

    /**
     * @return one entry for each call that ended, as {@code TYPE name OUTCOME}
     */
    public List<String> ended() {
        return List.copyOf(ended);
    }
}

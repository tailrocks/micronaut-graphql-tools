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
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome;
import io.micronaut.http.HttpHeaders;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A client observer that records the HTTP status of each response and the end of each call.
 */
@Singleton
@Requires(property = "registry.observer", value = "true")
public final class RecordingObserver implements GraphQLClientObserver {

    private final List<String> ended = new CopyOnWriteArrayList<>();
    private final List<Integer> statuses = new CopyOnWriteArrayList<>();

    @Override
    public Object start(@Nullable String operationName, OperationType operationType) {
        return operationName;
    }

    @Override
    public void responseReceived(Object token, int status, HttpHeaders headers) {
        statuses.add(status);
    }

    @Override
    public void end(Object token, @Nullable String operationName, OperationType operationType, GraphQLClientOutcome outcome) {
        ended.add(operationType + " " + operationName + " " + outcome);
    }

    /**
     * @return one entry for each call that ended, as {@code TYPE name OUTCOME}
     */
    public List<String> ended() {
        return List.copyOf(ended);
    }

    /**
     * @return the HTTP status of each response that an observer was given, in order
     */
    public List<Integer> statuses() {
        return List.copyOf(statuses);
    }
}

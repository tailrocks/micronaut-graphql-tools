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
package io.micronaut.graphql.tools.client.builder;

import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome;
import io.micronaut.http.HttpHeaders;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * An observer that records what it sees as one line for each event: {@code start <name> <type>}, {@code response <status> <token>
 * <retry-after>} and {@code end <name> <outcome>}.
 */
public class RecordingObserver implements GraphQLClientObserver {

    private final List<String> events = new CopyOnWriteArrayList<>();
    private final List<Object> startedTokens = new CopyOnWriteArrayList<>();
    private final List<Object> responseTokens = new CopyOnWriteArrayList<>();
    private final List<Object> endedTokens = new CopyOnWriteArrayList<>();

    @Override
    public Object start(String operationName, OperationType operationType) {
        events.add("start " + operationName + " " + operationType);
        Object token = new Object();
        startedTokens.add(token);
        return token;
    }

    @Override
    public void responseReceived(Object token, int status, HttpHeaders headers) {
        responseTokens.add(token);
        events.add("response " + status + " " + headers.get("X-Server-Token") + " " + headers.get("Retry-After"));
    }

    @Override
    public void end(Object token, String operationName, OperationType operationType, GraphQLClientOutcome outcome) {
        endedTokens.add(token);
        events.add("end " + operationName + " " + outcome);
    }

    /**
     * @return what the observer saw, in order
     */
    public List<String> events() {
        return events;
    }

    /**
     * @return the tokens that {@code start} returned, in order
     */
    public List<Object> startedTokens() {
        return startedTokens;
    }

    /**
     * @return the tokens that {@code responseReceived} was given, in order
     */
    public List<Object> responseTokens() {
        return responseTokens;
    }

    /**
     * @return the tokens that {@code end} was given, in order
     */
    public List<Object> endedTokens() {
        return endedTokens;
    }
}

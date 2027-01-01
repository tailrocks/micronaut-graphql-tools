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
package io.micronaut.graphql.tools.internal.protection;

import graphql.ExecutionInput;
import graphql.GraphqlErrorBuilder;
import graphql.execution.preparsed.PreparsedDocumentEntry;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import graphql.language.Definition;
import graphql.language.Document;
import graphql.language.OperationDefinition;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutClaim;
import io.micronaut.http.HttpMethod;
import io.micronaut.http.HttpRequest;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * The library's {@link PreparsedDocumentProvider} when the endpoint serves {@code GET}: the document that the execution
 * parses (or takes from the {@link DocumentCache}) is the one whose operation type is checked, so nothing is parsed twice. A
 * {@code GET} or {@code HEAD} request, or an operation of the Apollo WebSocket protocol, whose selected operation is a mutation fails
 * with {@link MutationOverGetException} before any resolver runs; what is checked is the {@code ExecutionInput} that is executed, after
 * a {@code GraphQLExecutionInputCustomizer} changed it. Every other request, and every operation of another transport, takes the
 * delegate's path unchanged.
 */
@Internal
public final class GetMutationGuard implements PreparsedDocumentProvider {

    @Nullable
    private final PreparsedDocumentProvider delegate;

    /**
     * @param delegate the provider that parses and caches, or null to parse on every request
     */
    public GetMutationGuard(@Nullable PreparsedDocumentProvider delegate) {
        this.delegate = delegate;
    }

    @Override
    public CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput executionInput,
                                                                      Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        ExecutionState state = ExecutionState.of(executionInput.getGraphQLContext());
        boolean apollo = state != null && state.refusesMutations();
        CompletableFuture<PreparsedDocumentEntry> parsed = delegate == null
                ? CompletableFuture.completedFuture(parseAndValidate.apply(executionInput))
                : delegate.getDocumentAsync(executionInput, parseAndValidate);
        TimeoutClaim claim = executionInput.getGraphQLContext().get(TimeoutClaim.SELECTION);
        if (claim != null) {
            // an execution that a resolver starts with a copy of this context must not say what this operation is
            executionInput.getGraphQLContext().delete(TimeoutClaim.SELECTION);
        }
        CompletableFuture<PreparsedDocumentEntry> resolved = claim == null ? parsed : parsed.thenApply(entry -> {
            Document document = entry.getDocument();
            if (document != null) {
                claim.selected(selectedMutation(document, executionInput.getOperationName()) != null);
                if (claim.lateQuery()) {
                    // the client has its answer: nothing of the query may run, the fetchers of the application included
                    ExecutionState late = ExecutionState.of(executionInput.getGraphQLContext());
                    if (late != null) {
                        late.markTimedOut();
                    }
                    return new PreparsedDocumentEntry(GraphqlErrorBuilder.newError()
                            .message("The operation did not answer within the response timeout.").build());
                }
            }
            return entry;
        });
        if (!apollo && !isGet(state)) {
            return resolved;
        }
        if (resolved.isDone() && !resolved.isCompletedExceptionally()) {
            return check(resolved.join(), executionInput, resolved, apollo);
        }
        return resolved.thenCompose(entry -> check(entry, executionInput, CompletableFuture.completedFuture(entry), apollo));
    }

    private static CompletableFuture<PreparsedDocumentEntry> check(PreparsedDocumentEntry entry, ExecutionInput input,
                                                                   CompletableFuture<PreparsedDocumentEntry> same, boolean apollo) {
        Document document = entry.getDocument();
        if (document != null) {
            OperationDefinition mutation = selectedMutation(document, input.getOperationName());
            if (mutation != null) {
                return CompletableFuture.failedFuture(apollo ? MutationOverGetException.overApollo(mutation.getName())
                        : new MutationOverGetException(mutation.getName()));
            }
        }
        return same;
    }

    /**
     * @param document      the parsed document
     * @param operationName the requested operation name, or null
     * @return the mutation that the request selects, or null when it selects another kind of operation or none
     */
    @Nullable
    public static OperationDefinition selectedMutation(Document document, @Nullable String operationName) {
        OperationDefinition operation = select(document, operationName);
        return operation != null && operation.getOperation() == OperationDefinition.Operation.MUTATION ? operation : null;
    }

    // An empty name is not a missing one: graphql-java runs the first operation of the document for it, several included, so that
    // is the operation to check. A missing name selects only a single operation.
    @Nullable
    private static OperationDefinition select(Document document, @Nullable String operationName) {
        OperationDefinition only = null;
        List<Definition> definitions = document.getDefinitions();
        for (int i = 0; i < definitions.size(); i++) {
            if (definitions.get(i) instanceof OperationDefinition operation) {
                if (operationName != null) {
                    if (operationName.isEmpty() || operationName.equals(operation.getName())) {
                        return operation;
                    }
                } else if (only == null) {
                    only = operation;
                } else {
                    return null;
                }
            }
        }
        return operationName == null ? only : null;
    }

    private static boolean isGet(@Nullable ExecutionState state) {
        if (state == null || state.getTransport() != GraphQLTransport.HTTP) {
            return false;
        }
        HttpRequest<?> request = state.getHttpRequest();
        return request != null && (request.getMethod() == HttpMethod.GET || request.getMethod() == HttpMethod.HEAD);
    }

    /**
     * Present on graphql-java lines that declare it abstract; later lines dropped it.
     *
     * @param executionInput   the input
     * @param parseAndValidate parses and validates the query
     * @return the entry
     */
    public PreparsedDocumentEntry getDocument(ExecutionInput executionInput,
                                              Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        return getDocumentAsync(executionInput, parseAndValidate).join();
    }
}

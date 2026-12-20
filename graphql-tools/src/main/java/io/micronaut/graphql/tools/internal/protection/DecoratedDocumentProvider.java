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
import graphql.execution.preparsed.PreparsedDocumentEntry;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * The library's {@link PreparsedDocumentProvider} when the application declares {@link GraphQLDocumentProviderDecorator}
 * beans: it runs the chain of decorators, the first one in bean order outermost, and the delegate (the document cache, or a
 * provider that parses every time) at the end of it. The only allocation per request beyond the decorators' own is one
 * {@code next} function per decorator.
 */
@Internal
public final class DecoratedDocumentProvider implements PreparsedDocumentProvider {

    private final GraphQLDocumentProviderDecorator[] decorators;

    private final PreparsedDocumentProvider delegate;

    /**
     * @param decorators the decorators in bean order, lowest order first; the first one runs first
     * @param delegate   the provider that the innermost decorator reaches
     */
    public DecoratedDocumentProvider(List<GraphQLDocumentProviderDecorator> decorators, PreparsedDocumentProvider delegate) {
        this.decorators = decorators.toArray(new GraphQLDocumentProviderDecorator[0]);
        this.delegate = delegate;
    }

    @Override
    public CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput executionInput,
                                                                      Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        return link(0, executionInput, parseAndValidate);
    }

    private CompletableFuture<PreparsedDocumentEntry> link(int index, ExecutionInput input,
                                                           Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        if (index == decorators.length) {
            return delegate.getDocumentAsync(input, parseAndValidate);
        }
        return decorators[index].getDocument(input, next -> link(index + 1, next, parseAndValidate));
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

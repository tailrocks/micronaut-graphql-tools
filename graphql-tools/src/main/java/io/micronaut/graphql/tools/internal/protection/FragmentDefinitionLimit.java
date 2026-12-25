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
import graphql.execution.AbortExecutionException;
import graphql.execution.instrumentation.DocumentAndVariables;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters;
import graphql.execution.preparsed.PreparsedDocumentEntry;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import graphql.language.Definition;
import graphql.language.FragmentDefinition;
import io.micronaut.core.annotation.Internal;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/**
 * The limit {@code protection.max-fragments} on the number of fragment definitions of a document. The instrumentation counts
 * them in the parsed document and aborts over the limit. {@link #answering} turns that abort into the
 * entry of a document with one error, so that the request ends like any other with an error, whichever
 * {@link PreparsedDocumentProvider} is installed, and the document cache keeps nothing of it.
 */
@Internal
public final class FragmentDefinitionLimit extends SimplePerformantInstrumentation {

    private final int max;

    /**
     * @param max the most fragment definitions that a document may have, at least 1
     */
    public FragmentDefinitionLimit(int max) {
        this.max = max;
    }

    @Override
    public DocumentAndVariables instrumentDocumentAndVariables(DocumentAndVariables documentAndVariables,
                                                               InstrumentationExecutionParameters parameters,
                                                               InstrumentationState state) {
        List<Definition> definitions = documentAndVariables.getDocument().getDefinitions();
        int fragments = 0;
        for (int i = 0; i < definitions.size(); i++) {
            if (definitions.get(i) instanceof FragmentDefinition) {
                fragments++;
            }
        }
        if (fragments > max) {
            throw new TooManyFragments("maximum number of fragment definitions exceeded " + fragments + " > " + max);
        }
        return documentAndVariables;
    }

    /**
     * @param provider the provider of the {@code GraphQL} instance
     * @return a provider that answers the abort of this limit with an entry that holds its error
     */
    public PreparsedDocumentProvider answering(PreparsedDocumentProvider provider) {
        return new Answering(provider);
    }

    private static final class Answering implements PreparsedDocumentProvider {

        private final PreparsedDocumentProvider delegate;

        private Answering(PreparsedDocumentProvider delegate) {
            this.delegate = delegate;
        }

        @Override
        public CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput executionInput,
                                                                          Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
            CompletableFuture<PreparsedDocumentEntry> parsed;
            try {
                parsed = delegate.getDocumentAsync(executionInput, parseAndValidate);
            } catch (RuntimeException e) {
                return CompletableFuture.completedFuture(entry(e));
            }
            if (parsed.isDone() && !parsed.isCompletedExceptionally()) {
                return parsed;
            }
            return parsed.exceptionally(Answering::entry);
        }

        // the abort arrives as it was thrown, or wrapped by a provider that parses on another thread
        private static PreparsedDocumentEntry entry(Throwable failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof TooManyFragments refused) {
                    return new PreparsedDocumentEntry(refused);
                }
            }
            if (failure instanceof RuntimeException e) {
                throw e;
            }
            throw new CompletionException(failure);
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

    private static final class TooManyFragments extends AbortExecutionException {

        private TooManyFragments(String message) {
            super(message);
        }

        // an answer to the client, not a fault: no stack trace
        @Override
        public Throwable fillInStackTrace() {
            return this;
        }
    }
}

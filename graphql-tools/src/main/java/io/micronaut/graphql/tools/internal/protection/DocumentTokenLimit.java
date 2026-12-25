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
import graphql.GraphQLContext;
import graphql.execution.AbortExecutionException;
import graphql.execution.preparsed.PreparsedDocumentEntry;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import graphql.language.SourceLocation;
import graphql.parser.InvalidSyntaxException;
import graphql.parser.ParserOptions;
import graphql.parser.ParsingListener;
import io.micronaut.core.annotation.Internal;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/**
 * {@code protection.max-tokens}: a limit on the size of a document, in tokens. The parser counts the tokens while it reads the
 * document, with a {@link ParsingListener} in the {@link ParserOptions} of that one reading: the other options are those of
 * graphql-java for operations, its own token limit included, so the limit can only refuse more. Options that the application
 * put into the {@code GraphQLContext} of a request are used as they are, without this limit. Schema files are read elsewhere.
 */
@Internal
public final class DocumentTokenLimit implements PreparsedDocumentProvider {

    private final int max;
    private final PreparsedDocumentProvider delegate;

    /**
     * @param max      the most tokens that a document may have, at least 1
     * @param delegate the provider of the {@code GraphQL} instance, which parses and caches
     */
    public DocumentTokenLimit(int max, PreparsedDocumentProvider delegate) {
        this.max = max;
        this.delegate = delegate;
    }

    @Override
    public CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput executionInput,
                                                                      Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        CompletableFuture<PreparsedDocumentEntry> parsed;
        try {
            parsed = delegate.getDocumentAsync(executionInput, input -> limited(input, parseAndValidate));
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(entry(e));
        }
        if (parsed.isDone() && !parsed.isCompletedExceptionally()) {
            return parsed;
        }
        return parsed.exceptionally(DocumentTokenLimit::entry);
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

    private PreparsedDocumentEntry limited(ExecutionInput input, Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        GraphQLContext context = input.getGraphQLContext();
        if (context.hasKey(ParserOptions.class)) {
            return parseAndValidate.apply(input);
        }
        ParserOptions defaults = ParserOptions.getDefaultOperationParserOptions();
        Counter counter = new Counter(max, defaults.getParsingListener());
        // transform does not carry readerTrackData over
        context.put(ParserOptions.class, defaults.transform(options -> options
                .readerTrackData(defaults.isReaderTrackData())
                .parsingListener(counter)));
        PreparsedDocumentEntry entry;
        try {
            entry = parseAndValidate.apply(input);
        } finally {
            context.delete(ParserOptions.class);
        }
        // thrown, not returned: a cache must not keep the entry of graphql-java for a refused document
        if (counter.refusal != null) {
            throw new TooManyTokens(counter.refusal.getMessage());
        }
        return entry;
    }

    // the refusal arrives as it was thrown, or wrapped by a provider that parses on another thread
    private static PreparsedDocumentEntry entry(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof TooManyTokens refused) {
                return new PreparsedDocumentEntry(refused);
            }
        }
        if (failure instanceof RuntimeException e) {
            throw e;
        }
        throw new CompletionException(failure);
    }

    /** Counts the tokens of one reading of a document. */
    private static final class Counter implements ParsingListener {

        private final int max;
        private final ParsingListener next;
        private int tokens;
        private Refusal refusal;

        private Counter(int max, ParsingListener next) {
            this.max = max;
            this.next = next;
        }

        @Override
        public void onToken(ParsingListener.Token token) {
            next.onToken(token);
            if (++tokens > max) {
                refusal = new Refusal("maximum number of tokens in a document exceeded, the limit is " + max);
                throw refusal;
            }
        }
    }

    // ends the parsing as a failure of graphql-java's own kind, so that the instrumentations see the parse end
    private static final class Refusal extends InvalidSyntaxException {

        private Refusal(String message) {
            super(message, (SourceLocation) null, null, null, null);
        }

        // an answer to the client, not a fault: no stack trace
        @Override
        public Throwable fillInStackTrace() {
            return this;
        }
    }

    private static final class TooManyTokens extends AbortExecutionException {

        private TooManyTokens(String message) {
            super(message);
        }

        // an answer to the client, not a fault: no stack trace
        @Override
        public Throwable fillInStackTrace() {
            return this;
        }
    }
}

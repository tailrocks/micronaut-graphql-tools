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
package io.micronaut.graphql.tools.customizer;

import graphql.ExecutionInput;
import graphql.execution.preparsed.PreparsedDocumentEntry;
import io.micronaut.core.annotation.NonNull;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * A link in the chain that looks up the parsed document of an execution, so that an application can guard what the
 * execution parses, or resolve the query text that is looked up (a persisted-query hash, say), without losing the
 * library's parsed-document cache and without implementing graphql-java's {@code PreparsedDocumentProvider}.
 *
 * <p>Every bean of this type is a link. The links are ordered by
 * {@link io.micronaut.core.annotation.Order @Order} on the bean class or factory method, or by
 * {@link io.micronaut.core.order.Ordered#getOrder()} if the bean implements {@code Ordered}. The bean with the lowest
 * order is the outermost link and runs first on every execution, like the lowest order of a
 * {@code GraphQLFieldFetcherDecorator}. {@code next} calls the following link; the last link's
 * {@code next} reaches the library's document cache, or, when
 * {@code micronaut.graphql.tools.protection.document-cache-size} is {@code 0}, a lookup that parses and validates every
 * time.</p>
 *
 * <p>A link runs on every execution, whether the document comes from the cache or not, so a guard judges a cached
 * document again. To reject an operation, return a completed future of an entry that carries errors
 * ({@code new PreparsedDocumentEntry(error)}): no resolver runs. The document of a cached entry is shared by every
 * request with the same text, so never mutate it. Continue on the future that {@code next} returns, for example with
 * {@code thenApply}, and not on another executor, so that the propagated context stays in place.</p>
 *
 * <p>A link may call {@code next} with another {@link ExecutionInput}, and then the cache is keyed by that input's query
 * text. graphql-java hands the transformed input to the execution only when the document is parsed, that is on a cache miss;
 * on a cache hit the execution continues with the original input. So change only the query text that is looked up and
 * parsed. Other changes to the input, such as the variables or the operation name, do not reliably reach the
 * execution.</p>
 *
 * <p>An application that provides its own {@code GraphQL} bean gets none from the library, so these beans are not called.
 * A {@link GraphQLBuilderCustomizer} that calls {@code preparsedDocumentProvider(...)} still replaces everything the
 * library installed, these links included.</p>
 */
@FunctionalInterface
public interface GraphQLDocumentProviderDecorator {

    /**
     * Looks up the document of an execution.
     *
     * @param input the input of the execution, or the one that the previous (outer) link passed on
     * @param next  calls the following link, and finally the library's cache; call it to keep the cache
     * @return the future of the entry, never {@code null}
     */
    @NonNull
    CompletableFuture<PreparsedDocumentEntry> getDocument(@NonNull ExecutionInput input,
                                                          @NonNull Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next);

}

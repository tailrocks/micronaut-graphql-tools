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
package io.micronaut.graphql.tools.opentelemetry;

import graphql.GraphQLContext;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;

/**
 * What the request instrumenter sees of a server request: the type that an {@code AttributesExtractor} bean and a
 * {@code SpanNameExtractor} bean are declared for, as {@code AttributesExtractor<GraphQLServerRequest, ExecutionResult>} and
 * {@code SpanNameExtractor<GraphQLServerRequest>}. The library implements it; an application only reads it.
 *
 * <p>The operation is known once the request reaches it, after parsing and validation. An extractor that runs before that (the
 * {@code onStart} of an attributes extractor) reads {@code null} for the name and the type, and so does any extractor of a
 * request that fails before its operation is reached.</p>
 *
 * <p>An extractor should not throw, but one that does cannot hurt the request span: the module logs the exception at warn level
 * (the stack trace once for each extractor class, then one line for each later failure) and skips the attributes extractor for
 * that call, or keeps the default span name when a name extractor throws. A name extractor that returns a null or blank name
 * also keeps the default span name; that is logged at warn level once, then at debug level.</p>
 */
@Experimental
public interface GraphQLServerRequest {

    /**
     * @return the GraphQL context of the execution, where the context contributors put what the request knows
     */
    @NonNull
    GraphQLContext getContext();

    /**
     * @return the name of the operation, cut to 256 characters when it is longer, or null for an anonymous operation or while
     * the operation is not known
     */
    @Nullable
    String getOperationName();

    /**
     * @return {@code query}, {@code mutation} or {@code subscription}, or null while the operation is not known or when the request
     * never reaches one
     */
    @Nullable
    String getOperationType();

}

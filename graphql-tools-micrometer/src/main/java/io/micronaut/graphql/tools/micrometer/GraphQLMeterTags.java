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
package io.micronaut.graphql.tools.micrometer;

import graphql.ExecutionResult;
import graphql.GraphQLContext;
import io.micrometer.core.instrument.Tag;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.Nullable;

/**
 * Adds tags to the {@link GraphQLMetrics#REQUEST_TIMER} timer of a server request. Every bean of this type is asked once for
 * each request, when the request ends, and the tags it returns are added to the built-in ones.
 *
 * <p>The built-in tags are {@link GraphQLMetrics#OPERATION_TAG} (capped, see
 * {@code micronaut.metrics.binders.graphql.max-operations}) and {@link GraphQLMetrics#OUTCOME_TAG}. A tag of a bean with one of
 * those keys is ignored. A bean that adds nothing returns an empty iterable. The module adds no {@code type} tag of its own,
 * because a new tag on an existing meter changes it for every dashboard that reads it: a bean adds
 * {@code Tag.of("type", operationType)} when an application wants it.</p>
 *
 * <p>The cap applies to the built-in operation tag only. A bean receives the operation name of the request as the client sent
 * it, and it keeps the cardinality of its own tags bounded: each distinct combination of tag values is a meter that the
 * registry holds for the life of the application. A registry that needs the same tag keys on every timer of a name (for example
 * Prometheus) rejects a timer whose keys differ from the first one registered, and the application then loses that timer: a
 * bean returns the same keys for every request, with a fixed placeholder value where it has nothing to say. The bean runs on
 * the thread that completes the request, so it must not block.</p>
 *
 * <p>A bean that throws, or returns a null tag or an iterable that holds one, loses its tags for that request: the module logs
 * the exception at warn level (the stack trace once for each bean class, then one line for each later failure) and records the
 * timer with the tags of the other beans and the built-in ones. {@code Tag.of}
 * rejects a null value, so a bean that reads a value of the context that may be missing uses a placeholder.</p>
 */
@Experimental
@FunctionalInterface
public interface GraphQLMeterTags {

    /**
     * @param operationName the name of the operation, or null for an anonymous one
     * @param operationType {@code query}, {@code mutation} or {@code subscription}, or null when the operation was never reached
     * @param result        the result, null when the execution failed
     * @param context       the GraphQL context of the execution, where the context contributors put what the request knows
     * @return the tags to add to the timer of this request
     */
    Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                       GraphQLContext context);

}

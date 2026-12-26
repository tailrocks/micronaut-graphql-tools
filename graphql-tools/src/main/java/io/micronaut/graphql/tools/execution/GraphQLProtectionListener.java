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
package io.micronaut.graphql.tools.execution;

import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.NonNull;

/**
 * Observes what the depth and complexity limits measure, so that a limit can be chosen from metrics and so that rejections
 * can be counted. Register a bean of this type; every bean is called, in bean order.
 *
 * <p>With no bean of this type the library does nothing here: it installs no instrumentation and the request path has no
 * extra work and no extra allocation. With one or more beans each executed operation is measured, with the same counting as
 * the limits ({@code protection.count-fragments} included). The measurement does not depend on a limit: it happens with
 * {@code max-depth} and {@code max-complexity} at {@code 0}, so the numbers exist before the first limit is set.</p>
 *
 * <p>The method runs on the thread that executes the operation, before any resolver, and must not block. An
 * exception or an error that it throws is logged at WARN (the first one of each kind with its stack trace, the later ones as one line, at
 * most one a minute) and ignored: a faulty listener neither fails the operation nor turns a rejection into a success. It is
 * called for an operation that has parsed and validated; an operation that fails validation is not measured.</p>
 *
 * <p>The listeners belong to the library's {@code GraphQL} bean. An application that provides its own {@code GraphQL} bean
 * gets none of these calls.</p>
 *
 * @since 1.0.0
 */
@Experimental
@FunctionalInterface
public interface GraphQLProtectionListener {

    /**
     * Called once for each operation that is executed, before the limits reject it.
     *
     * @param measurement what the operation measured and how the limits judge it
     */
    void onMeasured(@NonNull GraphQLProtectionMeasurement measurement);

}

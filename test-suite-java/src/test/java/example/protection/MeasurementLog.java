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
package example.protection;

import graphql.ExecutionInput;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// tag::listener[]
@Singleton
@Requires(env = ProtectionExtensionsFactory.ENVIRONMENT)
public class MeasurementLog implements GraphQLProtectionListener {

    private final List<String> lines = new CopyOnWriteArrayList<>();

    @Override
    public void measured(ExecutionInput input, String operationName, int depth, long complexity) {
        // record the numbers in a histogram; tag it with the name only when the names are bounded
        lines.add("measured " + operationName + " depth=" + depth + " complexity=" + complexity);
    }

    @Override
    public void rejected(ExecutionInput input, String operationName, String limit, int max) {
        lines.add("rejected " + operationName + " " + limit + "=" + max);
    }
    // end::listener[]

    public List<String> lines() {
        return lines;
    }

}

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
package example.tester;

import graphql.GraphQLContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.execution.GraphQLContextContributor;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import jakarta.inject.Singleton;

import java.util.Map;

// tag::contributor[]
@Singleton
@Requires(env = TesterFixtures.TESTER)
public class TesterExtensionsContributor implements GraphQLContextContributor {

    @Override
    public void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
        Object persisted = request.getExecutionInput().getExtensions().get("persistedQuery");
        if (persisted instanceof Map<?, ?> values && values.get("sha256Hash") != null) {
            context.put("tester.hash", values.get("sha256Hash"));
        }
    }

}
// end::contributor[]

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
package example.tester

import graphql.GraphQLContext
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import jakarta.inject.Singleton

// tag::contributor[]
@Singleton
@Requires(env = [TESTER])
class TesterExtensionsContributor : GraphQLContextContributor {

    override fun contribute(context: GraphQLContext, request: GraphQLExecutionRequest) {
        val persisted = request.executionInput.extensions["persistedQuery"]
        val hash = (persisted as? Map<*, *>)?.get("sha256Hash")
        if (hash != null) {
            context.put("tester.hash", hash)
        }
    }
}
// end::contributor[]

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
package example.observability

import graphql.ExecutionResult
import graphql.GraphQLContext
import io.micrometer.core.instrument.Tag
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.execution.GraphQLRequestObserver
import io.micronaut.graphql.tools.micrometer.GraphQLMeterTags
import io.micronaut.graphql.tools.opentelemetry.GraphQLServerRequest
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.AttributesBuilder
import io.opentelemetry.context.Context
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor
import jakarta.inject.Singleton
import java.util.concurrent.CopyOnWriteArrayList

// The environment that turns these beans on, next to the observability fixtures
const val EXTENSIONS = "observability-extensions"

// tag::observer[]
@Singleton
@Requires(env = [EXTENSIONS])
class RecordedRequests : GraphQLRequestObserver {

    val events: MutableList<String> = CopyOnWriteArrayList()

    override fun start(context: GraphQLContext): Any {
        events.add("start")
        return "token"
    }

    override fun operationStarted(token: Any?, context: GraphQLContext, operationName: String?, operationType: String) {
        events.add("operationStarted $token $operationName $operationType")
    }

    override fun dispatched(token: Any?) {
        events.add("dispatched $token")
    }

    override fun end(
        token: Any?,
        operationName: String?,
        operationType: String?,
        result: ExecutionResult?,
        failure: Throwable?,
        context: GraphQLContext,
    ) {
        events.add("end $token $operationName $operationType errors=${result?.errors?.size ?: 0}")
    }
}
// end::observer[]

// tag::meter-tags[]
@Singleton
@Requires(env = [EXTENSIONS])
class OperationTypeTag : GraphQLMeterTags {

    override fun tags(
        operationName: String?,
        operationType: String?,
        result: ExecutionResult?,
        context: GraphQLContext,
    ): Iterable<Tag> = listOf(Tag.of("type", operationType ?: "none"))
}
// end::meter-tags[]

// tag::span-attributes[]
@Singleton
@Requires(env = [EXTENSIONS])
class ErrorCountAttribute : AttributesExtractor<GraphQLServerRequest, ExecutionResult> {

    override fun onStart(attributes: AttributesBuilder, parentContext: Context, request: GraphQLServerRequest) {
    }

    override fun onEnd(
        attributes: AttributesBuilder,
        context: Context,
        request: GraphQLServerRequest,
        result: ExecutionResult?,
        error: Throwable?,
    ) {
        if (result != null) {
            attributes.put(AttributeKey.longKey("app.graphql.errors"), result.errors.size.toLong())
        }
    }
}
// end::span-attributes[]

// tag::span-name-extractor[]
@Singleton
@Requires(env = [EXTENSIONS])
class SpanNameWithType : SpanNameExtractor<GraphQLServerRequest> {

    override fun extract(request: GraphQLServerRequest): String =
        "graphql ${request.operationType} ${request.operationName ?: "anonymous"}"
}
// end::span-name-extractor[]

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
package example.hooks

import graphql.ExecutionInput
import graphql.GraphQLContext
import graphql.schema.idl.SchemaParser
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.graphql.tools.upload.GraphQLUploadRoute
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.web.router.RouteAttributes
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

// The environment of the hooks for server code: a context element, the request of a context in an input customizer,
// the mark of the upload route, and a field below one that is held until the client has left.
const val SERVER_HOOKS = "server-hooks"

object Hooks {
    val transports: MutableList<String> = CopyOnWriteArrayList()
    val uploadRoutes: MutableList<Boolean> = CopyOnWriteArrayList()

    @Volatile var held = CompletableFuture<HookNode>()

    @Volatile var heldStarted = CountDownLatch(1)

    @Volatile var childCalled = CountDownLatch(1)
}

@Factory
class HooksFixtures {

    @Bean
    @Singleton
    @Requires(env = [SERVER_HOOKS])
    fun hooksSchema() = GraphQLTypeDefinitionRegistryCustomizer { registry ->
        registry.merge(
            SchemaParser().parse(
                "extend type Query { hookUser: String! hookHeld: HookNode! }\ntype HookNode { child: String! }\n"
            )
        )
    }
}

data class HookUser(val id: String) : PropagatedContextElement

@GraphQLType
class HookNode {

    val child: String
        get() {
            Hooks.childCalled.countDown()
            return "child"
        }
}

@Singleton
@GraphQLRootResolver
@Requires(env = [SERVER_HOOKS])
class HookQueries {

    fun hookUser(): String = PropagatedContext.getOrEmpty().find(HookUser::class.java).map { it.id }.orElse("none")

    fun hookHeld(): CompletionStage<HookNode> {
        Hooks.heldStarted.countDown()
        return Hooks.held
    }
}

@Singleton
@Requires(env = [SERVER_HOOKS])
class UserContributor : GraphQLContextContributor {

    override fun contribute(context: GraphQLContext, request: GraphQLExecutionRequest) {
        request.addToPropagatedContext(HookUser("user-1"))
    }
}

@Singleton
@Requires(env = [SERVER_HOOKS])
class TransportCustomizer : GraphQLExecutionInputCustomizer {

    override fun customize(
        input: ExecutionInput,
        httpRequest: HttpRequest<*>,
        response: MutableHttpResponse<String>?
    ): Publisher<ExecutionInput> {
        Hooks.transports.add(GraphQLExecutionRequest.of(input.graphQLContext).orElseThrow().transport.name)
        return Mono.just(input)
    }
}

@ServerFilter("/graphql")
@Requires(env = [SERVER_HOOKS])
class UploadMarks {

    @RequestFilter
    fun mark(request: HttpRequest<*>) {
        Hooks.uploadRoutes.add(
            RouteAttributes.getRouteMatch(request)
                .map { it.annotationMetadata.hasAnnotation(GraphQLUploadRoute::class.java) }
                .orElse(false)
        )
    }
}

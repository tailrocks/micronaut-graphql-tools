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
package example.hooks;

import graphql.ExecutionInput;
import graphql.schema.idl.SchemaParser;
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.propagation.PropagatedContextElement;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer;
import io.micronaut.graphql.tools.execution.GraphQLContextContributor;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.upload.GraphQLUploadRoute;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.web.router.RouteAttributes;
import jakarta.inject.Singleton;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

// The environment of the hooks for server code: a context element, the request of a context in an input customizer,
// the mark of the upload route, and a field below one that is held until the client has left.
@Factory
public class HooksFixtures {

    public static final String SERVER_HOOKS = "server-hooks";

    public static final List<String> TRANSPORTS = new CopyOnWriteArrayList<>();
    public static final List<Boolean> UPLOAD_ROUTES = new CopyOnWriteArrayList<>();
    public static volatile CompletableFuture<HookNode> held = new CompletableFuture<>();
    public static volatile CountDownLatch heldStarted = new CountDownLatch(1);
    public static volatile CountDownLatch childCalled = new CountDownLatch(1);

    @Bean
    @Singleton
    @Requires(env = SERVER_HOOKS)
    GraphQLTypeDefinitionRegistryCustomizer hooksSchema() {
        return registry -> registry.merge(new SchemaParser().parse(
                "extend type Query { hookUser: String! hookHeld: HookNode! }\ntype HookNode { child: String! }\n"));
    }

    public record HookUser(String id) implements PropagatedContextElement {
    }

    @GraphQLType
    public static class HookNode {

        public String getChild() {
            childCalled.countDown();
            return "child";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(env = SERVER_HOOKS)
    public static class Queries {

        public String hookUser() {
            return PropagatedContext.getOrEmpty().find(HookUser.class).map(HookUser::id).orElse("none");
        }

        public CompletionStage<HookNode> hookHeld() {
            heldStarted.countDown();
            return held;
        }
    }

    @Singleton
    @Requires(env = SERVER_HOOKS)
    public static class UserContributor implements GraphQLContextContributor {

        @Override
        public void contribute(graphql.GraphQLContext context, GraphQLExecutionRequest request) {
            request.addToPropagatedContext(new HookUser("user-1"));
        }
    }

    @Singleton
    @Requires(env = SERVER_HOOKS)
    public static class TransportCustomizer implements GraphQLExecutionInputCustomizer {

        @Override
        public Publisher<ExecutionInput> customize(ExecutionInput input, HttpRequest httpRequest, MutableHttpResponse<String> response) {
            TRANSPORTS.add(GraphQLExecutionRequest.of(input.getGraphQLContext()).orElseThrow().getTransport().name());
            return Mono.just(input);
        }
    }

    @ServerFilter("/graphql")
    @Requires(env = SERVER_HOOKS)
    public static class UploadMarks {

        @RequestFilter
        public void mark(HttpRequest<?> request) {
            UPLOAD_ROUTES.add(RouteAttributes.getRouteMatch(request)
                    .map(route -> route.getAnnotationMetadata().hasAnnotation(GraphQLUploadRoute.class))
                    .orElse(false));
        }
    }
}

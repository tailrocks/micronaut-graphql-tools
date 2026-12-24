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
package example.cancel

import graphql.schema.idl.SchemaParser
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.annotation.Filter
import io.micronaut.http.filter.HttpServerFilter
import io.micronaut.http.filter.ServerFilterChain
import io.micronaut.http.server.netty.NettyHttpRequest
import io.micronaut.scheduling.annotation.ExecuteOn
import io.netty.channel.Channel
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.reactivestreams.Publisher

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The fixtures of {@link NoFieldAfterDisconnectSpec}: they record which resolvers ran. */
@Factory
class NoFieldAfterDisconnectFixtures {

    static final String ENVIRONMENT = 'no-field-after-disconnect'

    static final List<String> calls = new CopyOnWriteArrayList<>()
    static volatile CountDownLatch gate
    static volatile CountDownLatch called
    static volatile Channel channel
    static volatile CompletableFuture<String> stays
    static volatile ThreadPoolExecutor ops

    static void reset() {
        calls.clear()
        gate = new CountDownLatch(1)
        called = new CountDownLatch(1)
        channel = null
        stays = new CompletableFuture<>()
    }

    @Bean
    @Singleton
    @Requires(env = 'no-field-after-disconnect')
    GraphQLTypeDefinitionRegistryCustomizer noFieldAfterDisconnectSchema() {
        { registry ->
            registry.merge(new SchemaParser().parse('''
                extend type Query { cancelStays: String hopParent: CancelNode }
                extend type Mutation { queuedWrite: String }
                type CancelNode { syncChild: String asyncChild: String hopChild: String }
            '''))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }

    @Bean(preDestroy = 'shutdownNow')
    @Singleton
    @Named('cancel-hop')
    @Requires(env = 'no-field-after-disconnect')
    ExecutorService cancelHop() {
        Executors.newSingleThreadExecutor()
    }

    @Bean(preDestroy = 'shutdownNow')
    @Singleton
    @Named('cancel-ops')
    @Requires(env = 'no-field-after-disconnect')
    ExecutorService cancelOps() {
        // kept, because the bean that Micronaut hands out wraps it
        ops = Executors.newFixedThreadPool(1) as ThreadPoolExecutor
        ops
    }

    @Filter('/graphql')
    @Requires(env = 'no-field-after-disconnect')
    static class ChannelFilter implements HttpServerFilter {
        @Override
        Publisher<MutableHttpResponse<?>> doFilter(HttpRequest<?> request, ServerFilterChain chain) {
            channel = (request as NettyHttpRequest).channelHandlerContext.channel()
            chain.proceed(request)
        }
    }

    @GraphQLType
    static class CancelNode {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(env = 'no-field-after-disconnect')
    static class Queries {

        CompletionStage<String> cancelStays() {
            calls << 'cancelStays'
            stays
        }

        @ExecuteOn('cancel-hop')
        CancelNode hopParent() {
            calls << 'hopParent'
            called.countDown()
            gate.await(20, TimeUnit.SECONDS)
            if (!channel.active) {
                // added after the close, so it is told after the listener of the library
                CountDownLatch told = new CountDownLatch(1)
                channel.closeFuture().addListener { told.countDown() }
                told.await(10, TimeUnit.SECONDS)
            }
            new CancelNode()
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(env = 'no-field-after-disconnect')
    static class Mutations {

        String queuedWrite() {
            calls << 'queuedWrite'
            'written'
        }
    }

    @Singleton
    @GraphQLTypeResolver(CancelNode)
    @Requires(env = 'no-field-after-disconnect')
    static class CancelNodeFields {

        String syncChild(CancelNode node) {
            calls << 'syncChild'
            'sync'
        }

        CompletionStage<String> asyncChild(CancelNode node) {
            calls << 'asyncChild'
            CompletableFuture.completedFuture('async')
        }

        @ExecuteOn('cancel-hop')
        String hopChild(CancelNode node) {
            calls << 'hopChild'
            'hop'
        }
    }
}

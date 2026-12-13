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
package example.diagnostics

import io.micronaut.context.BeanContext
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Property
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.AnnotationMetadata
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.BlockingHttpClient
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.HttpClientConfiguration
import io.micronaut.http.client.HttpClientRegistry
import io.micronaut.http.client.HttpVersionSelection
import io.micronaut.http.client.LoadBalancer
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.inject.InjectionPoint
import io.micronaut.retry.annotation.Retryable
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.reactivestreams.Publisher
import org.reactivestreams.Subscription
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@GraphQLClient(id = "retry-completion", schema = "server")
interface RetryCompletionClient {

    @Serdeable
    data class Viewer(val username: String)

    @Retryable(includes = [GraphQLTransportException::class], attempts = "3", delay = "1ms")
    @GraphQLOperation("query Profiles(\$contains: String!) { searchProfile(contains: \$contains) { username } }")
    suspend fun profiles(contains: String): List<Viewer>
}

@Factory
@Requires(property = "micronaut.graphql.tools.retry-completion-test", value = "true")
class RetryCompletionTransportFactory {

    @Singleton
    @Replaces(HttpClientRegistry::class)
    fun registry(): RetryCompletionHttpClientRegistry = RetryCompletionHttpClientRegistry()
}

class RetryCompletionHttpClientRegistry : HttpClientRegistry<HttpClient> {

    private val attempts = AtomicInteger()
    private val firstFailure = AtomicReference<(() -> Unit)?>(null)
    private val transport = object : HttpClient {
        override fun isRunning(): Boolean = true

        override fun toBlocking(): BlockingHttpClient = error("This fixture expects a non-blocking call")

        override fun <I : Any, O : Any, E : Any> exchange(
            request: HttpRequest<I>,
            bodyType: Argument<O>?,
            errorType: Argument<E>
        ): Publisher<HttpResponse<O>> {
            check(bodyType?.type == ByteArray::class.java && errorType.type == ByteArray::class.java)
            @Suppress("UNCHECKED_CAST")
            return responsePublisher() as Publisher<HttpResponse<O>>
        }
    }

    override fun getClient(annotationMetadata: AnnotationMetadata): HttpClient = transport

    override fun getClient(httpVersion: HttpVersionSelection, clientId: String, path: String?): HttpClient = transport

    override fun resolveClient(
        injectionPoint: InjectionPoint<*>?,
        loadBalancer: LoadBalancer?,
        configuration: HttpClientConfiguration?,
        beanContext: BeanContext
    ): HttpClient = transport

    override fun disposeClient(annotationMetadata: AnnotationMetadata) = Unit

    fun releaseFirstFailure() {
        checkNotNull(firstFailure.getAndSet(null)) { "the first transport failure was not captured" }.invoke()
    }

    fun attempts(): Int = attempts.get()

    fun close() {
        firstFailure.getAndSet(null)
    }

    private fun responsePublisher(): Publisher<HttpResponse<ByteArray>> {
        val attempt = attempts.incrementAndGet()
        return Publisher { subscriber ->
            if (attempt == 1) {
                subscriber.onSubscribe(object : Subscription {
                    override fun request(n: Long) = Unit
                    override fun cancel() = Unit
                })
                firstFailure.set { subscriber.onError(unavailable("first unavailable")) }
            } else {
                subscriber.onSubscribe(object : Subscription {
                    private val signalled = AtomicBoolean()

                    override fun request(n: Long) {
                        if (n <= 0 || !signalled.compareAndSet(false, true)) return
                        if (attempt == 2) {
                            // HttpClient's onSubscribe calls request(1); deliver the transport error on that same stack.
                            subscriber.onError(unavailable("second unavailable"))
                        } else {
                            subscriber.onNext(HttpResponse.ok(RESPONSE))
                            subscriber.onComplete()
                        }
                    }

                    override fun cancel() = Unit
                })
            }
        }
    }

    private fun unavailable(message: String): HttpClientResponseException = HttpClientResponseException(
        message,
        HttpResponse.status<ByteArray>(HttpStatus.SERVICE_UNAVAILABLE).body(message.toByteArray(Charsets.UTF_8))
    )

    private companion object {
        val RESPONSE = """{"data":{"searchProfile":[{"username":"bob"}]}}""".toByteArray(Charsets.UTF_8)
    }
}

@MicronautTest
@Property(name = "micronaut.server.port", value = "-1")
@Property(name = "micronaut.graphql.tools.retry-completion-test", value = "true")
class RetryCallCompletionTest {

    @Inject
    lateinit var client: RetryCompletionClient

    @Inject
    lateinit var registry: RetryCompletionHttpClientRegistry

    @Test
    fun aSynchronousRetryFailureDoesNotStrandTheSuspendedCall() {
        val result = CompletableFuture<List<RetryCompletionClient.Viewer>>()
        suspend { client.profiles("bob") }.startCoroutine(Continuation(EmptyCoroutineContext) { outcome ->
            outcome.fold(result::complete, result::completeExceptionally)
        })

        try {
            check(!result.isDone) { "the initial transport failure arrived before the suspend call returned" }
            // startCoroutine returns when the initial suspend call suspends; release its transport failure afterward.
            registry.releaseFirstFailure()

            val viewers: List<RetryCompletionClient.Viewer> = try {
                result.get(5, TimeUnit.SECONDS)
            } catch (timeout: TimeoutException) {
                fail("The suspended call did not finish after ${registry.attempts()} HTTP attempts", timeout)
            }
            assertEquals(listOf(RetryCompletionClient.Viewer("bob")), viewers)
            assertEquals(3, registry.attempts())
        } finally {
            registry.close()
        }
    }
}

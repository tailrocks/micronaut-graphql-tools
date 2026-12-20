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
package example.client

import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * A GraphQL endpoint that answers every request with the same viewer after a delay that a test sets, so that a client with a deadline
 * can be shown to give up on a slow server. It is mounted at `/slow/graphql`, away from the real endpoint of the application.
 */
// tag::server[]
@Controller("/slow")
class SlowServer {

    @Volatile
    private var delay: Duration = Duration.ZERO

    fun delay(delay: Duration) {
        this.delay = delay
    }

    @Post("/graphql")
    @Produces(MediaType.APPLICATION_JSON)
    fun graphql(): CompletableFuture<String> =
        CompletableFuture.supplyAsync(
            { """{"data":{"currentUser":{"username":"bob"}}}""" },
            CompletableFuture.delayedExecutor(delay.toMillis(), TimeUnit.MILLISECONDS)
        )

}
// end::server[]

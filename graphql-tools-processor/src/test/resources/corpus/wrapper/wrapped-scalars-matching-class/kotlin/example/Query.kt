package example

import io.micronaut.core.async.annotation.SingleResult
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import java.util.Optional
import java.util.concurrent.CompletableFuture

@Singleton
@GraphQLRootResolver
class Query {

    fun name(): Optional<String> = Optional.of("n")

    fun title(): CompletableFuture<String> = CompletableFuture.completedFuture("t")

    @SingleResult
    fun enabled(): Publisher<Boolean> = Flux.just(true)

    fun names(): List<String> = listOf("a")

}

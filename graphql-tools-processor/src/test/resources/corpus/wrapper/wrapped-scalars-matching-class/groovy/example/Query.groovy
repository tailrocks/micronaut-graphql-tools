package example

import io.micronaut.core.async.annotation.SingleResult
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import java.util.concurrent.CompletableFuture
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

@Singleton
@GraphQLRootResolver
class Query {

    Optional<String> name() {
        Optional.of("n")
    }

    CompletableFuture<String> title() {
        CompletableFuture.completedFuture("t")
    }

    @SingleResult
    Publisher<Boolean> enabled() {
        Flux.just(true)
    }

    List<String> names() {
        ["a"]
    }

}

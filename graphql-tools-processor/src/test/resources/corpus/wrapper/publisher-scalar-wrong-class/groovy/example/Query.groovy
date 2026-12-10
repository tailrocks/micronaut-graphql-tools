package example

import io.micronaut.core.async.annotation.SingleResult
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

@Singleton
@GraphQLRootResolver
class Query {

    @SingleResult
    Publisher<String> enabled() {
        Flux.just("yes")
    }

}

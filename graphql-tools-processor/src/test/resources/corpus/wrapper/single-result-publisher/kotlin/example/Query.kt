package example

import io.micronaut.core.async.annotation.SingleResult
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.reactivex.rxjava3.core.Maybe
import jakarta.inject.Singleton
import reactor.core.publisher.Flux

@Singleton
@GraphQLRootResolver
class Query {

    @SingleResult
    fun singleResultFlux(): Flux<String> = Flux.just("first", "ignored")

    fun rx3Maybe(): Maybe<String> = Maybe.just("maybe")

    fun manyStrings(): Flux<String> = Flux.just("x", "y")

}

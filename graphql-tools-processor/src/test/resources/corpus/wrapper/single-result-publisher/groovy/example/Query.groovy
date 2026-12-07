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
    Flux<String> singleResultFlux() {
        return Flux.just('first', 'ignored')
    }

    Maybe<String> rx3Maybe() {
        return Maybe.just('maybe')
    }

    Flux<String> manyStrings() {
        return Flux.just('x', 'y')
    }

}

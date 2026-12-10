package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import reactor.core.publisher.Flux

@Singleton
@GraphQLRootResolver
class Query {

    Flux<Integer> numbers() {
        Flux.just(1, 2)
    }

}

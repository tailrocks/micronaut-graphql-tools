package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import reactor.core.publisher.Flux

@Singleton
@GraphQLRootResolver
class Query {

    fun numbers(): Flux<Int> = Flux.just(1, 2)

}

package example

import io.micronaut.graphql.tools.annotation.GraphQLType

import reactor.core.publisher.Mono

@GraphQLType
class HandPA implements PA {

    Mono<String> x = Mono.just("x")

}

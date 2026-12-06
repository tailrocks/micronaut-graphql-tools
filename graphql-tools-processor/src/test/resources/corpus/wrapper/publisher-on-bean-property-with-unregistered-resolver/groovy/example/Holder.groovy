package example

import io.micronaut.graphql.tools.annotation.GraphQLType

import reactor.core.publisher.Mono

@GraphQLType
class Holder {

    Mono<String> name = Mono.just("name")

}

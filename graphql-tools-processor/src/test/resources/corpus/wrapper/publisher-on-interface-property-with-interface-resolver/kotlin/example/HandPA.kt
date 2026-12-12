package example

import io.micronaut.graphql.tools.annotation.GraphQLType

import reactor.core.publisher.Mono

@GraphQLType
class HandPA(val x: Mono<String> = Mono.just("x")) : PA

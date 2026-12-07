package example

import io.micronaut.graphql.tools.annotation.GraphQLType

import reactor.core.publisher.Mono

@GraphQLType
class Holder(val name: Mono<String> = Mono.just("name"))

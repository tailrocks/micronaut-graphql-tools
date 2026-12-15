package example

import reactor.core.publisher.Mono

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    val name: Mono<String> = Mono.just("name")

    @GraphQLField
    fun hello(input: HelloInput): String = input.text

}

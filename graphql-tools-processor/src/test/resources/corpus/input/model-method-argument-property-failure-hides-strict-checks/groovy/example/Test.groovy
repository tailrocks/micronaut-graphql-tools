package example

import reactor.core.publisher.Mono

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    Mono<String> getName() {
        return Mono.just("name")
    }

    @GraphQLField
    String hello(HelloInput input) {
        return input.text
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

import reactor.core.publisher.Mono;

@GraphQLType
public class HandPA implements PA {

    public Mono<String> getX() {
        return Mono.just("x");
    }

}

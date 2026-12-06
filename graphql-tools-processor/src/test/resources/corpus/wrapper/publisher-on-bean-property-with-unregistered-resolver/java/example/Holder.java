package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

import reactor.core.publisher.Mono;

@GraphQLType
public class Holder {

    public Mono<String> getName() {
        return Mono.just("name");
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLIgnore;
import io.micronaut.graphql.tools.annotation.GraphQLType;

import reactor.core.publisher.Mono;

@GraphQLType
public class Holder {

    @GraphQLIgnore
    public Mono<String> getName() {
        return Mono.just("name");
    }

    public String name() {
        return "name";
    }

}

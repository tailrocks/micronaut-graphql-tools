package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

import reactor.core.publisher.Mono;

@GraphQLType
public class Holder {

    @GraphQLField("title")
    public Mono<String> getName() {
        return Mono.just("name");
    }

}

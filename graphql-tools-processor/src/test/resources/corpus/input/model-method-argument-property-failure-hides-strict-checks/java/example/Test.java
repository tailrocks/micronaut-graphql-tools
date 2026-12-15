package example;

import reactor.core.publisher.Mono;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {


    public Mono<String> getName() {
        return Mono.just("name");
    }

    @GraphQLField
    public String hello(HelloInput input) {
        return input.getText();
    }

}

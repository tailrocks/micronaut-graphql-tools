package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import reactor.core.publisher.Mono;

@Singleton
@GraphQLRootResolver
public class Query {


    public String plain() {
        return "plain";
    }

    public Mono<Item> nonNullNone() {
        return Mono.empty();
    }

}

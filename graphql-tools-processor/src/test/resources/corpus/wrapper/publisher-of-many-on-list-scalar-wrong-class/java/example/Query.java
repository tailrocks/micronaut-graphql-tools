package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import reactor.core.publisher.Flux;

@Singleton
@GraphQLRootResolver
public class Query {

    public Flux<Integer> numbers() {
        return Flux.just(1, 2);
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Singleton
@GraphQLRootResolver
public class Query {


    public String plain() {
        return "plain";
    }

    public Mono<Item> failing() {
        return Mono.error(new IllegalStateException("boom"));
    }

    public Flux<Item> failingMany() {
        return Flux.concat(Flux.just(new Item("x")), Flux.error(new IllegalStateException("boom")));
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Singleton
@GraphQLRootResolver
public class Query {


    public Mono<Item> one(int id) {
        return Mono.just(new Item("item-" + id));
    }

    public Mono<Item> none() {
        return Mono.empty();
    }

    public Flux<Item> many() {
        return Flux.just(new Item("m1"), new Item("m2"), new Item("m3"));
    }

    public Flux<Item> noMany() {
        return Flux.empty();
    }

    public Flux<List<Integer>> nested() {
        return Flux.just(List.of(1, 2), List.of(3));
    }

}

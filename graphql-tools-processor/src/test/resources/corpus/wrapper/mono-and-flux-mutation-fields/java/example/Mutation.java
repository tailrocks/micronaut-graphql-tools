package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

@Singleton
@GraphQLRootResolver
public class Mutation {

    public Mono<Item> rename(String name) {
        return Mono.just(new Item(name));
    }

    public Flux<Item> renameAll(List<String> names) {
        return Flux.fromIterable(names).map(Item::new);
    }

}

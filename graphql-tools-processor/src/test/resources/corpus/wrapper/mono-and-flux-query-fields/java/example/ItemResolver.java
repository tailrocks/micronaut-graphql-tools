package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Singleton
@GraphQLTypeResolver(Item.class)
public class ItemResolver {

    public Mono<String> label(Item item) {
        return Mono.just("label-" + item.getName());
    }

    public Flux<String> tags(Item item) {
        return Flux.just("a", "b");
    }

}

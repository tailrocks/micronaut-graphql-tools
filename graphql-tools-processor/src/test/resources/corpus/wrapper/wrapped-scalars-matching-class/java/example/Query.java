package example;

import io.micronaut.core.async.annotation.SingleResult;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@Singleton
@GraphQLRootResolver
public class Query {

    public Optional<String> name() {
        return Optional.of("n");
    }

    public CompletableFuture<String> title() {
        return CompletableFuture.completedFuture("t");
    }

    @SingleResult
    public Publisher<Boolean> enabled() {
        return Flux.just(true);
    }

    public List<String> names() {
        return List.of("a");
    }

}

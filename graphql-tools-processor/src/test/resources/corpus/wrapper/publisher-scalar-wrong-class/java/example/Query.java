package example;

import io.micronaut.core.async.annotation.SingleResult;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

@Singleton
@GraphQLRootResolver
public class Query {

    @SingleResult
    public Publisher<String> enabled() {
        return Flux.just("yes");
    }

}

package example;

import io.micronaut.core.async.annotation.SingleResult;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

@Singleton
@GraphQLRootResolver
public class Query {

    public io.reactivex.rxjava3.core.Single<String> rx3Single() {
        return io.reactivex.rxjava3.core.Single.just("a");
    }

    public io.reactivex.rxjava3.core.Maybe<String> rx3Maybe() {
        return io.reactivex.rxjava3.core.Maybe.just("b");
    }

    public io.reactivex.rxjava3.core.Maybe<String> rx3EmptyMaybe() {
        return io.reactivex.rxjava3.core.Maybe.empty();
    }

    public io.reactivex.rxjava3.core.Completable rx3Completable() {
        return io.reactivex.rxjava3.core.Completable.complete();
    }

    public io.reactivex.Completable rx2Completable() {
        return io.reactivex.Completable.complete();
    }

    public io.reactivex.Single<String> rx2Single() {
        return io.reactivex.Single.just("c");
    }

    public io.reactivex.Maybe<String> rx2Maybe() {
        return io.reactivex.Maybe.just("d");
    }

    @SingleResult
    public Publisher<String> singleResultPublisher() {
        return Flux.just("f");
    }

    @SingleResult
    public Flux<String> singleResultFlux() {
        return Flux.just("g", "ignored");
    }

    public Flux<String> manyStrings() {
        return Flux.just("x", "y");
    }

}

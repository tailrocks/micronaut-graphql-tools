package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

import java.util.concurrent.CompletableFuture

@Singleton
@GraphQLRootResolver
class Query {

    io.micronaut.core.async.publisher.CompletableFuturePublisher<String> futurePublisher() {
        return new io.micronaut.core.async.publisher.CompletableFuturePublisher<String>({ CompletableFuture.supplyAsync { 'e' } })
    }

}

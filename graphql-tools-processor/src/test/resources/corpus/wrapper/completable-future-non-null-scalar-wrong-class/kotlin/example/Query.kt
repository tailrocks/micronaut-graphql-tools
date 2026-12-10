package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import java.util.concurrent.CompletableFuture

@Singleton
@GraphQLRootResolver
class Query {

    fun greeting(): CompletableFuture<Int> = CompletableFuture.completedFuture(1)

}

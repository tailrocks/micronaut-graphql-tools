package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

import java.util.concurrent.CompletionStage

@Singleton
@GraphQLRootResolver
class Query {

    fun value(): CompletionStage<*>? = null

}

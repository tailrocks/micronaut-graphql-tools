package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import java.util.concurrent.Future

@Singleton
@GraphQLRootResolver
class Query {

    fun describe(filter: Future<Filter>): String? = null

}

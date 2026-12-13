package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation
import kotlinx.coroutines.flow.Flow

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("subscription { bookAdded { id title } }")
    fun added(): Flow<Any?>

}

package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate

@Singleton
@Answering
@GraphQLRootResolver
interface Query {

    @GraphQLSchemaCoordinate('Query.nowhere')
    String hello()

}

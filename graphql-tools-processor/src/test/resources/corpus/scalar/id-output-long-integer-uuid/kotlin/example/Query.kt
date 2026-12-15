package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {

    fun rootId(): Long = 9007199254740993L

    fun entity(): Entity = Entity()

}

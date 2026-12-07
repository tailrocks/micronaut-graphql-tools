package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Profile {

    @GraphQLField
    fun displayName(): String = "display name"

    @GraphQLField
    fun displayName(env: DataFetchingEnvironment): String = "display name"

}

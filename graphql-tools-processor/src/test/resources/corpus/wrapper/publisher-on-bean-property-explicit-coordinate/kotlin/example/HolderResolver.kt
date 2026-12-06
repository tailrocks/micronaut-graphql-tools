package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(Holder::class)
class HolderResolver {

    @GraphQLSchemaCoordinate("Holder.name")
    fun label(holder: Holder): String = "resolved"

}

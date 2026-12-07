package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@Singleton
@GraphQLTypeResolver(Holder::class)
class HolderResolver {

    @GraphQLSchemaCoordinate("Holder.name")
    fun label(holder: Holder): String = "name"

}

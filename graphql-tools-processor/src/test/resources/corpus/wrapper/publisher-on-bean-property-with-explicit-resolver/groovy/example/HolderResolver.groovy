package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@Singleton
@GraphQLTypeResolver(Holder)
class HolderResolver {

    @GraphQLSchemaCoordinate("Holder.name")
    String label(Holder holder) {
        return "name"
    }

}

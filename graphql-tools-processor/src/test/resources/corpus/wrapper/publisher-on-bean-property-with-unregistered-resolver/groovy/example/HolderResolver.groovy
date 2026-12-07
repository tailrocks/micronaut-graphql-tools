package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@GraphQLTypeResolver(Holder)
class HolderResolver {

    @GraphQLSchemaCoordinate("Holder.name")
    String label(Holder holder) {
        return "name"
    }

}

package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(Holder)
class HolderResolver {

    @GraphQLSchemaCoordinate('Holder.name')
    String label(Holder holder) {
        return 'resolved'
    }

}

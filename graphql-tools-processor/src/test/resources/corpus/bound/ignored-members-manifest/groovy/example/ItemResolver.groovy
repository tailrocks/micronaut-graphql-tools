package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@Singleton
@GraphQLTypeResolver(Item)
class ItemResolver {

    String name(Item item) {
        return 'resolver'
    }

}

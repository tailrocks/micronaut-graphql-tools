package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@Singleton
@GraphQLTypeResolver(Item::class)
open class ItemResolver {

    open fun name(item: Item): String = "resolver"

}

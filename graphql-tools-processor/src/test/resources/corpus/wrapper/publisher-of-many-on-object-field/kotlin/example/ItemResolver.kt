package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

import org.reactivestreams.Publisher

@Singleton
@GraphQLTypeResolver(Item::class)
class ItemResolver {

    fun ticks(item: Item): Publisher<Int>? = null

}

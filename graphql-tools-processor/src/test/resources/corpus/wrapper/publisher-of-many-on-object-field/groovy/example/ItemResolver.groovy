package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

import org.reactivestreams.Publisher

@Singleton
@GraphQLTypeResolver(Item)
class ItemResolver {

    Publisher<Integer> ticks(Item item) {
        return null
    }

}

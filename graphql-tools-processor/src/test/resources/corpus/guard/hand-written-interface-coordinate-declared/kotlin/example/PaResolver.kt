package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(PA::class)
class PaResolver {

    @GraphQLSchemaCoordinate("PA.x")
    fun x(pa: PA): Int? = 1

}

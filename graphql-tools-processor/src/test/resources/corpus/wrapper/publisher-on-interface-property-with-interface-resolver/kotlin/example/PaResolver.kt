package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@Singleton
@GraphQLTypeResolver(PA::class)
class PaResolver {

    @GraphQLSchemaCoordinate("PA.x")
    fun x(pa: PA): String = "x"

}

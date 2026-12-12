package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@Singleton
@GraphQLTypeResolver(PA)
class PaResolver {

    @GraphQLSchemaCoordinate("PA.x")
    String x(PA pa) {
        return "x"
    }

}

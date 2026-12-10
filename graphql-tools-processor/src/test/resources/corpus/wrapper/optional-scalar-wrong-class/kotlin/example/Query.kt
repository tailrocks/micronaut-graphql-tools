package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import java.util.Optional

@Singleton
@GraphQLRootResolver
class Query {

    fun count(): Optional<Boolean> = Optional.of(true)

}

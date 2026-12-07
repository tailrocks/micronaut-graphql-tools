package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import java.lang.Integer as BoxedInteger

@Singleton
@GraphQLRootResolver
class Query {
    fun hello(): BoxedInteger = BoxedInteger::class.java.cast(1)
}

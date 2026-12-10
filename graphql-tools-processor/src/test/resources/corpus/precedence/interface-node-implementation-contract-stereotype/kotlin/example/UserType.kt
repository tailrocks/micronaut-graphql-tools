package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@Retention(AnnotationRetention.RUNTIME)
@GraphQLType(value = Node::class, name = "User")
annotation class UserType

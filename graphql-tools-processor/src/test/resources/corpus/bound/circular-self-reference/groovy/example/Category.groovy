package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Category {
    String name
    List<Category> children
    Category parent
}

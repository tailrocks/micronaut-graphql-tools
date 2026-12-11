package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Category {
    val name: String? = null
    val children: List<Category>? = null
    val parent: Category? = null
}

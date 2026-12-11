package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdPair {
    val first: OrdSameOne? = null
    val second: OrdSameTwo? = null
}

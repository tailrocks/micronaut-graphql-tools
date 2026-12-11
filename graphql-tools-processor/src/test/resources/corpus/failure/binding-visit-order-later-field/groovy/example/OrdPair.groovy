package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdPair {
    OrdSameOne first
    OrdSameTwo second
}

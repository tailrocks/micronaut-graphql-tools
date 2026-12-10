package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
interface Node {
    String getId()
}

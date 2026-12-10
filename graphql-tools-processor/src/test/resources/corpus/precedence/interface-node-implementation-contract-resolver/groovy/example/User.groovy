package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(value = Node, name = 'User')
class User implements Node {

    String id = '7'

}

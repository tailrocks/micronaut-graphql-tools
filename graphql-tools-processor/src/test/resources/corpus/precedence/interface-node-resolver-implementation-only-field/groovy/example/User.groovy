package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = 'User')
class User implements Node {

    String id = '7'
    String name = 'ann'

}

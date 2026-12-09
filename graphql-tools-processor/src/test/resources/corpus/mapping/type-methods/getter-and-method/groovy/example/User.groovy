package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class User {

    String getUsername() {
        'test'
    }

    @GraphQLField
    String username() {
        'test'
    }

}

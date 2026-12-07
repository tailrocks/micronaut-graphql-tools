package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Profile {

    @GraphQLField
    String displayName() {
        return 'display name'
    }

    @GraphQLField
    String displayName(DataFetchingEnvironment env) {
        return 'display name'
    }

}

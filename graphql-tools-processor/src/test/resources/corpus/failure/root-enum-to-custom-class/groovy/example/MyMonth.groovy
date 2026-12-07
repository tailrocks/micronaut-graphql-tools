package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class MyMonth {
    String getJanuary() {
        "JAN"
    }
}

package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Book {
    String getTitle() {
        return 'title'
    }

    Integer getPages() {
        return 120
    }
}

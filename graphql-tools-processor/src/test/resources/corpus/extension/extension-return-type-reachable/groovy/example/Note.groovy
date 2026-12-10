package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Note {
    String text = 'text'
}

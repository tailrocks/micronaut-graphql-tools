package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class NovelModel implements BookGraph {
    String getTitle() { 'title' }
}

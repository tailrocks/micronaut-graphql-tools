package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = 'BookListBlock')
class BookListBlock implements Block {

    String id = 'bestsellers'
    BlockKind kind = BlockKind.BOOKS

}

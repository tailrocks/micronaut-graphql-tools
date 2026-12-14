package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = "BookListBlock")
class BookListBlock : Block {

    override val id: String = "bestsellers"

    override val kind: BlockKind = BlockKind.BOOKS

}

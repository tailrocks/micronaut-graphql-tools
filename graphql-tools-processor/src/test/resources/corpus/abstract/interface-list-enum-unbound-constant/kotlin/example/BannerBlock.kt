package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = "BannerBlock")
class BannerBlock : Block {

    override val id: String = "banner"

    override val kind: BlockKind = BlockKind.BANNER

}

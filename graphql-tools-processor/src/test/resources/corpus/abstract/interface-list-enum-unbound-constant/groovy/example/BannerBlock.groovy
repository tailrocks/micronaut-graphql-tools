package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = 'BannerBlock')
class BannerBlock implements Block {

    String id = 'banner'
    BlockKind kind = BlockKind.BANNER

}

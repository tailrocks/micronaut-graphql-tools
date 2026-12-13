package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "BannerBlock")
public class BannerBlock implements Block {
    @Override
    public String getId() {
        return "banner";
    }

    @Override
    public BlockKind getKind() {
        return BlockKind.BANNER;
    }
}

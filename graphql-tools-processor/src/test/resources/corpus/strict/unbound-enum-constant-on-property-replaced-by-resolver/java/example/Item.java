package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Item {

    public LegacyKind getKind() {
        return LegacyKind.MANGA;
    }

}

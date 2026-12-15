package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;
import java.util.UUID;

@GraphQLType
public class Entity {

    public long getLongId() {
        return 42L;
    }

    public Long getBoxedLongId() {
        return 43L;
    }

    public int getIntId() {
        return 7;
    }

    public Integer getBoxedIntId() {
        return 8;
    }

    public UUID getUuidId() {
        return UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
    }

    public Long getMissingId() {
        return null;
    }

    public String getTextId() {
        return "abc";
    }

}

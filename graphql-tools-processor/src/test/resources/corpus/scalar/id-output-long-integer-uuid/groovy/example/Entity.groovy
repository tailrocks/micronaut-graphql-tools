package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
@CompileStatic
class Entity {

    long getLongId() {
        return 42L
    }

    Long getBoxedLongId() {
        return 43L
    }

    int getIntId() {
        return 7
    }

    Integer getBoxedIntId() {
        return 8
    }

    UUID getUuidId() {
        return UUID.fromString('123e4567-e89b-12d3-a456-426614174000')
    }

    Long getMissingId() {
        return null
    }

    String getTextId() {
        return 'abc'
    }

}

package example

import io.micronaut.graphql.tools.annotation.GraphQLType
import java.util.UUID

@GraphQLType
class Entity {

    val longId: Long = 42L

    val boxedLongId: Long? = 43L

    val intId: Int = 7

    val boxedIntId: Int? = 8

    val uuidId: UUID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")

    val missingId: Long? = null

    val textId: String = "abc"

}

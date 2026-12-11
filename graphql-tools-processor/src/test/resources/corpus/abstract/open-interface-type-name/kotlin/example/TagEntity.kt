package example

import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLType

@Introspected
@GraphQLType(name = "Tag")
interface TagEntity {

    val id: String

    val label: String

}

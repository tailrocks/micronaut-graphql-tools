package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Parcel {

    val id: String = "1"

    @get:GraphQLField("headline")
    @set:GraphQLIgnore
    var iOSTitle: String = "Fragile"

}

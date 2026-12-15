package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Test {


    private var name: String = ""

    fun setName(name: String) {
        this.name = name
    }

    @GraphQLField
    fun name(n: Int): String = name + n

}

package example

import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLInput

@GraphQLInput
class Rule {

    @GraphQLField("case")
    var caseValue: String = ""

    var title: String? = null

}

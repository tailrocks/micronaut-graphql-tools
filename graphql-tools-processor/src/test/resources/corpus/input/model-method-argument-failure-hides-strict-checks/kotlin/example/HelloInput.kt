package example

import io.micronaut.graphql.tools.annotation.GraphQLInput

@GraphQLInput
class HelloInput {

    var text: String = ""
    var extra: String = ""

}

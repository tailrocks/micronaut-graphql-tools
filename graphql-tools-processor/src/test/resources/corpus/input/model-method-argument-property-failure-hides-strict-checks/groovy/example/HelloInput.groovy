package example

import io.micronaut.graphql.tools.annotation.GraphQLInput

@GraphQLInput
class HelloInput {

    String text
    String extra

}

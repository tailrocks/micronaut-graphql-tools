package example

import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Item {

    @GraphQLIgnore
    String name = 'getter'

    String label = 'label'

}

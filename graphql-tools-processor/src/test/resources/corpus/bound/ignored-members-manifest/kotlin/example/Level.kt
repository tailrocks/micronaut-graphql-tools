package example

import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLIgnore

@Introspected
enum class Level {
    LOW, HIGH,
    @GraphQLIgnore
    INTERNAL_ONLY
}

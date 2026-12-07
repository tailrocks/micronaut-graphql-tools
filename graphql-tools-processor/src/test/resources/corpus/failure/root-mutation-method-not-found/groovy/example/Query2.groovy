package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@CompileStatic
@Singleton
@GraphQLRootResolver
class Query2 {
    @GraphQLIgnore
    String test2() { null }
}

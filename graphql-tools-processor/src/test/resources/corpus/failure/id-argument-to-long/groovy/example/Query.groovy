package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
@CompileStatic
class Query {

    String find(Long id) {
        return "found ${id}"
    }

}

package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
@CompileStatic
class Query {

    Double ratio() {
        return 1.5d
    }

}

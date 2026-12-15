package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
@CompileStatic
class Query {

    long rootId() {
        return 9007199254740993L
    }

    Entity entity() {
        return new Entity()
    }

}

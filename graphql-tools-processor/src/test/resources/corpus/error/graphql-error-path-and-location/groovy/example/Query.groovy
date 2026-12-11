package example

import graphql.GraphqlErrorException
import graphql.language.SourceLocation
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {

    String ok() {
        return 'fine'
    }

    String emptyPath() {
        throw GraphqlErrorException.newErrorException().message('Empty').path([]).build()
    }

    String withPath() {
        throw GraphqlErrorException.newErrorException().message('Custom').path(['custom', 0])
                .sourceLocation(new SourceLocation(7, 8)).build()
    }

}

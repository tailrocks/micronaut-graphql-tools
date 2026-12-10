package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {

    List<Section> sections() {
        return [new TextSection(), new MediaSection()]
    }

}

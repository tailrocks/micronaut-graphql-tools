package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {

    TextSection text() {
        return new TextSection()
    }

    List<Section> sections() {
        return [new TextSection(), new MediaSection()]
    }

}

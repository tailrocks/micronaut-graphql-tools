package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {
    OrdA deep() { null }

    OrdB wide() { null }

    OrdPair pair() { null }

    OrdUnionMarker union() { null }

    OrdNodeMarker node() { null }
}

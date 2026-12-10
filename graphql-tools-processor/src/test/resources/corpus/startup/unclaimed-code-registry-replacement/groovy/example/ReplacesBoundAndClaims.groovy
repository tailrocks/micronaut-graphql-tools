package example

import graphql.schema.FieldCoordinates
import graphql.schema.GraphQLCodeRegistry
import graphql.schema.StaticDataFetcher
import graphql.schema.idl.RuntimeWiring
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer
import jakarta.inject.Singleton

@Singleton
class ReplacesBoundAndClaims implements GraphQLRuntimeWiringCustomizer {

    @Override
    Set<FieldCoordinates> getClaimedFields() {
        return [FieldCoordinates.coordinates('Query', 'version'), FieldCoordinates.coordinates('Book', 'isbn')] as Set
    }

    @Override
    void customize(RuntimeWiring.Builder builder) {
        builder.codeRegistry(GraphQLCodeRegistry.newCodeRegistry()
                .dataFetcher(FieldCoordinates.coordinates('Query', 'version'), new StaticDataFetcher('1.0'))
                .dataFetcher(FieldCoordinates.coordinates('Book', 'isbn'), new StaticDataFetcher('978-0'))
                .dataFetcher(FieldCoordinates.coordinates('Query', 'hello'), new StaticDataFetcher('replaced')))
    }
}

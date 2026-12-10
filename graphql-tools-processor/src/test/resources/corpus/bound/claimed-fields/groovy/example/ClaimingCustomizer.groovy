package example

import graphql.schema.FieldCoordinates
import graphql.schema.StaticDataFetcher
import graphql.schema.idl.RuntimeWiring
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer
import jakarta.inject.Singleton

@Singleton
class ClaimingCustomizer implements GraphQLRuntimeWiringCustomizer {

    @Override
    Set<FieldCoordinates> getClaimedFields() {
        return [FieldCoordinates.coordinates('Query', 'version'), FieldCoordinates.coordinates('Book', 'isbn')] as Set
    }

    @Override
    void customize(RuntimeWiring.Builder builder) {
        builder.type('Query') { it.dataFetcher('version', new StaticDataFetcher('1.0')) }
        builder.type('Book') { it.dataFetcher('isbn', new StaticDataFetcher('978-0')) }
    }
}

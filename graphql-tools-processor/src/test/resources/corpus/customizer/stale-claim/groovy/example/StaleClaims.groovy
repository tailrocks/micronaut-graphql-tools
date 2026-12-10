package example

import graphql.schema.FieldCoordinates
import graphql.schema.idl.RuntimeWiring
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer
import jakarta.inject.Singleton

@Singleton
class StaleClaims implements GraphQLRuntimeWiringCustomizer {

    @Override
    Set<FieldCoordinates> getClaimedFields() {
        return [FieldCoordinates.coordinates('Query', 'version'), FieldCoordinates.coordinates('Book', 'price'),
                FieldCoordinates.coordinates('Missing', 'field'), FieldCoordinates.coordinates('Node', 'id')] as Set
    }

    @Override
    void customize(RuntimeWiring.Builder builder) {
    }
}

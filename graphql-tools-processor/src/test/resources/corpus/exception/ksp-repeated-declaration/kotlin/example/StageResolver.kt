package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(HandOpenStage::class)
class StageResolver {

    @GraphQLSchemaCoordinate("HandOpenStage.level")
    fun level(stage: HandOpenStage): Int? = stage.level

}

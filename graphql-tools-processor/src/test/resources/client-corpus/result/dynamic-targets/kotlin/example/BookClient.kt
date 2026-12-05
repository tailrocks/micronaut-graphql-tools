package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("MapText")
    fun mapText(): Map<String, Any?>

    @GraphQLOperation("MapStatus")
    fun mapStatus(): Map<String, Any?>

    @GraphQLOperation("MapTexts")
    fun mapTexts(): Map<String, Any?>

    @GraphQLOperation("MapMoment")
    fun mapMoment(): Map<String, Any?>

    @GraphQLOperation("MapBook")
    fun mapBook(): Map<String, Any?>

    @GraphQLOperation("MapNode")
    fun mapNode(): Map<String, Any?>

    @GraphQLOperation("MapSearch")
    fun mapSearch(): Map<String, Any?>

    @GraphQLOperation("MapJson")
    fun mapJson(): Map<String, Any?>

    @GraphQLOperation("ObjectText")
    fun objectText(): Any

    @GraphQLOperation("ObjectArrayText")
    fun objectArrayText(): Array<Any>

    @GraphQLOperation("ObjectTexts")
    fun objectTexts(): Any

    @GraphQLOperation("ObjectArrayData")
    fun objectArrayData(): Array<Any>
}

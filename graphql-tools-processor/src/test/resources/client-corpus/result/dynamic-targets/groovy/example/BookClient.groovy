package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = 'books')
interface BookClient {

    @GraphQLOperation('MapText')
    Map<String, Object> mapText()

    @GraphQLOperation('MapStatus')
    Map<String, Object> mapStatus()

    @GraphQLOperation('MapTexts')
    Map<String, Object> mapTexts()

    @GraphQLOperation('MapMoment')
    Map<String, Object> mapMoment()

    @GraphQLOperation('MapBook')
    Map<String, Object> mapBook()

    @GraphQLOperation('MapNode')
    Map<String, Object> mapNode()

    @GraphQLOperation('MapSearch')
    Map<String, Object> mapSearch()

    @GraphQLOperation('MapJson')
    Map<String, Object> mapJson()

    @GraphQLOperation('ObjectText')
    Object objectText()

    @GraphQLOperation('ObjectArrayText')
    Object[] objectArrayText()

    @GraphQLOperation('ObjectTexts')
    Object objectTexts()

    @GraphQLOperation('ObjectArrayData')
    Object[] objectArrayData()
}

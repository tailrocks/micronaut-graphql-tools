package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

class IncludedData {
    String value
    String kind
}

@GraphQLClient(schema = 'books')
interface BookClient {

    @GraphQLOperation('TypeName')
    String typeName()

    @GraphQLOperation('WrongTypeName')
    int wrongTypeName()

    @GraphQLOperation('Schema')
    Map<String, Object> schema()

    @GraphQLOperation('WrongSchema')
    String wrongSchema()

    @GraphQLOperation('Type')
    Map<String, Object> type()

    @GraphQLOperation('WrongType')
    String wrongType()

    @GraphQLOperation('WrongDataTypeName')
    Data wrongDataTypeName()

    @GraphQLOperation('IncludedTypeName')
    IncludedData includedTypeName()
}

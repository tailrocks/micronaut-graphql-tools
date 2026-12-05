package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

data class IncludedData(val value: String, val kind: String)

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("TypeName")
    fun typeName(): String

    @GraphQLOperation("WrongTypeName")
    fun wrongTypeName(): Int

    @GraphQLOperation("Schema")
    fun schema(): Map<String, Any?>

    @GraphQLOperation("WrongSchema")
    fun wrongSchema(): String

    @GraphQLOperation("Type")
    fun type(): Map<String, Any?>?

    @GraphQLOperation("WrongType")
    fun wrongType(): String?

    @GraphQLOperation("WrongDataTypeName")
    fun wrongDataTypeName(): Data

    @GraphQLOperation("IncludedTypeName")
    fun includedTypeName(): IncludedData
}

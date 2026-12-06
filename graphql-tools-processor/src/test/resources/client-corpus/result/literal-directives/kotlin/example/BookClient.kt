package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("IncludeTrue")
    fun includeTrue(): Int

    @GraphQLOperation("SkipFalse")
    fun skipFalse(): Int

    @GraphQLOperation("InlineIncludeTrue")
    fun inlineIncludeTrue(): BookResult

    @GraphQLOperation("SpreadSkipFalse")
    fun spreadSkipFalse(): BookResult

    @GraphQLOperation("FieldNever")
    fun fieldNever(): BookResult

    @GraphQLOperation("InlineNever")
    fun inlineNever(): BookResult

    @GraphQLOperation("SpreadNever")
    fun spreadNever(): BookResult

    @GraphQLOperation("MultipleRoot")
    fun multipleRoot(): Data
}

data class BookResult(val id: String, val count: Int)

data class Data(val book: BookResult)

package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = 'books')
interface BookClient {

    @GraphQLOperation('IncludeTrue')
    int includeTrue()

    @GraphQLOperation('SkipFalse')
    int skipFalse()

    @GraphQLOperation('InlineIncludeTrue')
    BookResult inlineIncludeTrue()

    @GraphQLOperation('SpreadSkipFalse')
    BookResult spreadSkipFalse()

    @GraphQLOperation('FieldNever')
    BookResult fieldNever()

    @GraphQLOperation('InlineNever')
    BookResult inlineNever()

    @GraphQLOperation('SpreadNever')
    BookResult spreadNever()

    @GraphQLOperation('MultipleRoot')
    Data multipleRoot()
}

class BookResult {
    String id
    int count
}

class Data {
    BookResult book
}

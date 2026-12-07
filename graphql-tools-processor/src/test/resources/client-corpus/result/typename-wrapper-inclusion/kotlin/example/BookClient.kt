package example

import com.fasterxml.jackson.annotation.JsonTypeInfo
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("WrapperObject")
    fun wrapperObject(): List<ObjectWrapped>

    @GraphQLOperation("WrapperArray")
    fun wrapperArray(): List<ArrayWrapped>
}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.WRAPPER_OBJECT, property = "__typename")
class ObjectWrapped

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.WRAPPER_ARRAY, property = "__typename")
class ArrayWrapped

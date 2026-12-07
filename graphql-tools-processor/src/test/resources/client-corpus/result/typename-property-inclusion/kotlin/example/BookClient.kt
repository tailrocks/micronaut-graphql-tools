package example

import com.fasterxml.jackson.annotation.JsonTypeInfo
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("Property")
    fun property(): List<PropertyTyped>

    @GraphQLOperation("Existing")
    fun existing(): List<ExistingTyped>
}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "__typename")
class PropertyTyped

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "__typename")
class ExistingTyped

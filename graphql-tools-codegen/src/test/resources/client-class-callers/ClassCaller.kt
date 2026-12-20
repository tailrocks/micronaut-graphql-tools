package com.example.caller

import com.example.ClientOperations
import com.example.model.GetBookBook
import com.example.model.GetUserUser
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.InputValue
import java.util.concurrent.CompletableFuture

object KotlinClassCaller {

    fun bind(client: GraphQLHttpClient): ClientOperations = ClientOperations(client)

    // the payload of a nullable root field is nullable, and the nullability of the interface method carries over
    fun blocking(operations: ClientOperations, id: String): GetBookBook? = operations.getBook(id)

    fun future(operations: ClientOperations, id: String): CompletableFuture<GetBookBook?> = operations.getBookAsync(id)

    fun count(operations: ClientOperations): Int = operations.bookCount()

    fun titles(operations: ClientOperations): List<String> = operations.titles()

    fun user(operations: ClientOperations, id: String): GetUserUser? =
        operations.getUser(id, InputValue.omitted(), InputValue.of(5))
}

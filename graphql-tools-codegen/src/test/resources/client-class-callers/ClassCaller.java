package com.example.caller;

import com.example.ClientOperations;
import com.example.model.GetBookBook;
import com.example.model.GetUserUser;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.InputValue;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class ClassCaller {

    private ClassCaller() {
    }

    public static ClientOperations bind(GraphQLHttpClient client) {
        return new ClientOperations(client);
    }

    public static @Nullable GetBookBook blocking(ClientOperations operations, String id) {
        return operations.getBook(id);
    }

    public static CompletableFuture<@Nullable GetBookBook> future(ClientOperations operations, String id) {
        return operations.getBookAsync(id);
    }

    public static int count(ClientOperations operations) {
        return operations.bookCount();
    }

    public static CompletableFuture<Integer> countFuture(ClientOperations operations) {
        return operations.bookCountAsync();
    }

    public static List<String> titles(ClientOperations operations) {
        return operations.titles();
    }

    public static @Nullable GetUserUser user(ClientOperations operations, String id) {
        return operations.getUser(id, InputValue.omitted(), InputValue.of(5));
    }
}

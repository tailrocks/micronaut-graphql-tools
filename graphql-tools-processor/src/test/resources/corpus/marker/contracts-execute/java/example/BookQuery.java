package example;

import io.micronaut.graphql.tools.annotation.GraphQLIgnore;
import jakarta.inject.Singleton;

@Singleton
public class BookQuery implements BookQueryContract {

    @Override
    public Book book(String id) {
        return new Book(id, "Title " + id);
    }

    public String helper() {
        return "not a field";
    }

    @GraphQLIgnore
    public String ignored() {
        return "ignored";
    }

}

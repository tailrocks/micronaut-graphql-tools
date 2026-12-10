package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<Book> books(BookFilter filter) {
        List<Book> all = List.of(
                new Book("First", 50, new Author("Ann"), List.of("a")),
                new Book("Second", 150, new Author("Bob"), List.of("a", "b")));
        return all.stream()
                .filter(book -> filter == null
                        || ((filter.title() == null || book.title().equals(filter.title()))
                        && (filter.minPages() == null || book.pages() >= filter.minPages())
                        && (filter.tags() == null || book.tags().containsAll(filter.tags()))))
                .toList();
    }
}

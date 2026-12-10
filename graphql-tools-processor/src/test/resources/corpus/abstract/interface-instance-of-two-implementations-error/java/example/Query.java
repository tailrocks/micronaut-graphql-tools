package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {
    public ItemGraph item(boolean bundle) {
        if (bundle) {
            BundleModel box = new BundleModel();
            box.setTitle("Box set");
            return box;
        }
        PrintedModel book = new PrintedModel();
        book.setTitle("Paperback");
        return book;
    }
}

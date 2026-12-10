package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<Shape> shapes() {
        return List.of(new Circle("c", 1.5d), new Square("s", 2.0d));
    }
}

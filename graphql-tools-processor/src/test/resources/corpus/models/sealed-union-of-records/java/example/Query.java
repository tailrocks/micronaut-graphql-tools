package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<Payload> payloads() {
        return List.of(new Receipt("r-1"), new Timeout("slow", 3), new Denied("no"));
    }
}

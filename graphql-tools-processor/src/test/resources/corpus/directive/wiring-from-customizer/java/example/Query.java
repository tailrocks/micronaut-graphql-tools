package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import java.util.List;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public User me() {
        return new User();
    }

    public List<User> users() {
        return List.of(new User());
    }

    public List<String> items(Integer limit) {
        return List.of("item");
    }

    public String old() {
        return "old";
    }

    public String shout() {
        return "shout";
    }

    public Long amount() {
        return 1L;
    }

}

package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;

@Singleton
@GraphQLTypeResolver(Node.class)
public class NodeResolver {

    public String name(Node node) {
        return "user-" + node.getId();
    }

}

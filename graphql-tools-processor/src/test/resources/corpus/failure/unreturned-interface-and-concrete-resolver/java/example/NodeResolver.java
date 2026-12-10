package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Node.class)
public class NodeResolver {

    public String label(Node node) {
        return "label of " + node.getId();
    }

}

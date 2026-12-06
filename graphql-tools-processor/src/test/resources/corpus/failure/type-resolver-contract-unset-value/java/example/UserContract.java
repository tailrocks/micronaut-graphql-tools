package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;

@GraphQLTypeResolver
public interface UserContract {

    String gravatar(User user);

}

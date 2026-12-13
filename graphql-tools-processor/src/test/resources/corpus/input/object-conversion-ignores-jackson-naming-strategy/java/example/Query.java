package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {


    public String register(RegistrationInput input) {
        return input.getEmail() + " (" + input.getDisplayName() + ") born " + input.getBirthday()
                + " (" + input.getBirthday().getClass().getSimpleName() + ") confirmed " + input.getConfirmedAt();
    }

}

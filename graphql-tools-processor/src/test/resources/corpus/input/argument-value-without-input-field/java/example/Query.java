package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {


    public String labelled(UnmappedWrapperInput input) {
        return input.getLabel() + " " + (input.getNote().isOmitted() ? "omitted" : input.getNote().getRequired());
    }

}

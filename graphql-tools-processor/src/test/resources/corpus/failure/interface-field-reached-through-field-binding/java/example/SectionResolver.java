package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Section.class)
public class SectionResolver {

    public Extra extra(Section section) {
        return new Extra();
    }

}

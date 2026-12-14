package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {


    public Double distance(Point point) {
        return Math.sqrt(point.getX() * point.getX() + point.getY() * point.getY());
    }

}

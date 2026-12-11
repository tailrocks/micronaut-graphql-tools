package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public OrdA deep() {
        return null;
    }

    public OrdB wide() {
        return null;
    }

    public OrdPair pair() {
        return null;
    }

    public OrdUnionMarker union() {
        return null;
    }

    public OrdNodeMarker node() {
        return null;
    }

}

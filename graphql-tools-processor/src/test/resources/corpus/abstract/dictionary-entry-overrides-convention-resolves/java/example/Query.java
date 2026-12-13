package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {


    public List<OverrideResult> results() {
        return List.of(new EtaExplicit(), new ThetaGraph());
    }

}

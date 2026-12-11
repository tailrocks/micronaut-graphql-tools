package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

@Singleton
@GraphQLRootResolver
public class Query {

    public OptionalInt count() {
        return OptionalInt.of(3);
    }

    public OptionalInt absentCount() {
        return OptionalInt.empty();
    }

    public OptionalLong big() {
        return OptionalLong.of(9000000000L);
    }

    public OptionalLong absentBig() {
        return OptionalLong.empty();
    }

    public OptionalDouble ratio() {
        return OptionalDouble.of(1.5d);
    }

    public OptionalDouble absentRatio() {
        return OptionalDouble.empty();
    }

    public List<OptionalInt> counts() {
        return List.of(OptionalInt.of(1), OptionalInt.empty(), OptionalInt.of(3));
    }

}

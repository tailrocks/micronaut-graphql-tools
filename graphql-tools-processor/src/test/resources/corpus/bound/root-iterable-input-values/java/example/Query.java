package example;

import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public String hello(HelloInput input) {
        check(List.of("test1", "test2").equals(input.getTestList()), "testList");
        check(new LinkedHashSet<>(List.of("test1", "test2")).equals(input.getTestSet()), "testSet");
        check(new LinkedList<>(List.of("test1", "test2")).equals(input.getTestQueue()), "testQueue");
        check(List.of("test1", "test2").equals(input.getTestIterable()), "testIterable");
        return "World";
    }

    private static void check(boolean ok, String name) {
        if (!ok) {
            throw new IllegalStateException(name);
        }
    }

}

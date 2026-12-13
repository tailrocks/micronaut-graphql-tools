package example;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public Set<String> testSet() {
        return new LinkedHashSet<>(List.of("test1", "test2"));
    }

    public Queue<String> testQueue() {
        return new LinkedList<>(List.of("test1", "test2"));
    }

    public Iterable<String> testIterable() {
        return List.of("test1", "test2");
    }

    public Iterator<String> testIterator() {
        return List.of("test1", "test2").iterator();
    }

}

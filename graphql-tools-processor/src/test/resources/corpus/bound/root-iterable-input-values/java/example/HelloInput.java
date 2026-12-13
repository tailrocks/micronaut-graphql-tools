package example;

import java.util.List;
import java.util.Queue;
import java.util.Set;
import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class HelloInput {

    private List<String> testList;
    private Set<String> testSet;
    private Queue<String> testQueue;
    private Iterable<String> testIterable;

    public List<String> getTestList() {
        return testList;
    }

    public void setTestList(List<String> testList) {
        this.testList = testList;
    }

    public Set<String> getTestSet() {
        return testSet;
    }

    public void setTestSet(Set<String> testSet) {
        this.testSet = testSet;
    }

    public Queue<String> getTestQueue() {
        return testQueue;
    }

    public void setTestQueue(Queue<String> testQueue) {
        this.testQueue = testQueue;
    }

    public Iterable<String> getTestIterable() {
        return testIterable;
    }

    public void setTestIterable(Iterable<String> testIterable) {
        this.testIterable = testIterable;
    }

}

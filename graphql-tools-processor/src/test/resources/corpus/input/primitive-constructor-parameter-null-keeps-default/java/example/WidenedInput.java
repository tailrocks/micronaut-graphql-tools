package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class WidenedInput {

    private final int count;

    public WidenedInput(int count) {
        this.count = count;
    }

    public Integer getCount() {
        return count;
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class A {

    private Shared shared;

    public Shared getShared() {
        return shared;
    }

    public void setShared(Shared shared) {
        this.shared = shared;
    }

}

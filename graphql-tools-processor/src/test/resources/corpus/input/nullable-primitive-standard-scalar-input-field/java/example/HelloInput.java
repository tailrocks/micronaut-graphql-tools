package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class HelloInput {

    private int testInt1;
    private int testInt2;

    public int getTestInt1() {
        return testInt1;
    }

    public void setTestInt1(int testInt1) {
        this.testInt1 = testInt1;
    }

    public int getTestInt2() {
        return testInt2;
    }

    public void setTestInt2(int testInt2) {
        this.testInt2 = testInt2;
    }

}

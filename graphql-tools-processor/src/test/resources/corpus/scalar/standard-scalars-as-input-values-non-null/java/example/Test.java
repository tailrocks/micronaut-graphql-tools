package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {

    @GraphQLField
    public String hello(HelloInput input) {
        return "testString=" + input.getTestString() + " " + "testBoolean1=" + input.isTestBoolean1() + " " + "testBoolean2=" + input.getTestBoolean2() + " " + "testInt1=" + input.getTestInt1() + " " + "testInt2=" + input.getTestInt2() + " " + "testFloat1=" + input.getTestFloat1() + " " + "testFloat2=" + input.getTestFloat2() + " " + "testID=" + input.getTestID();
    }

}

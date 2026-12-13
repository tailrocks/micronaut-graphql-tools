package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Test {

    @GraphQLField
    public String hello(String testString, boolean testBoolean1, Boolean testBoolean2, int testInt1, Integer testInt2, float testFloat1, Float testFloat2, String testID) {
        return "testString=" + testString + " " + "testBoolean1=" + testBoolean1 + " " + "testBoolean2=" + testBoolean2 + " " + "testInt1=" + testInt1 + " " + "testInt2=" + testInt2 + " " + "testFloat1=" + testFloat1 + " " + "testFloat2=" + testFloat2 + " " + "testID=" + testID;
    }

}

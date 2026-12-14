package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class RequiredTest {

    public String getTestString() {
        return "test";
    }

    public boolean isTestBoolean1() {
        return true;
    }

    public Boolean getTestBoolean2() {
        return Boolean.FALSE;
    }

    public int getTestInt1() {
        return Integer.MAX_VALUE;
    }

    public Integer getTestInt2() {
        return Integer.valueOf(Integer.MIN_VALUE);
    }

    public float getTestFloat1() {
        return Float.MAX_VALUE;
    }

    public Float getTestFloat2() {
        return Float.valueOf(Float.MIN_VALUE);
    }

    public String getTestID() {
        return "id";
    }

}

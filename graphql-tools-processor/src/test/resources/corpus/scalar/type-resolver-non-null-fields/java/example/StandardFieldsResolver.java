package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(StandardFields.class)
public class StandardFieldsResolver {

    public String testString(StandardFields source) {
        return "test";
    }

    public boolean testBoolean1(StandardFields source) {
        return true;
    }

    public Boolean testBoolean2(StandardFields source) {
        return Boolean.FALSE;
    }

    public int testInt1(StandardFields source) {
        return Integer.MAX_VALUE;
    }

    public Integer testInt2(StandardFields source) {
        return Integer.valueOf(Integer.MIN_VALUE);
    }

    public float testFloat1(StandardFields source) {
        return Float.MAX_VALUE;
    }

    public Float testFloat2(StandardFields source) {
        return Float.valueOf(Float.MIN_VALUE);
    }

    public String testID(StandardFields source) {
        return "id";
    }

}

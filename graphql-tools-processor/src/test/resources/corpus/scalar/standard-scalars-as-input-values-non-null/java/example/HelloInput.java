package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class HelloInput {

    private String testString;
    private boolean testBoolean1;
    private Boolean testBoolean2;
    private int testInt1;
    private Integer testInt2;
    private float testFloat1;
    private Float testFloat2;
    private String testID;

    public String getTestString() {
        return testString;
    }

    public void setTestString(String testString) {
        this.testString = testString;
    }

    public boolean isTestBoolean1() {
        return testBoolean1;
    }

    public void setTestBoolean1(boolean testBoolean1) {
        this.testBoolean1 = testBoolean1;
    }

    public Boolean getTestBoolean2() {
        return testBoolean2;
    }

    public void setTestBoolean2(Boolean testBoolean2) {
        this.testBoolean2 = testBoolean2;
    }

    public int getTestInt1() {
        return testInt1;
    }

    public void setTestInt1(int testInt1) {
        this.testInt1 = testInt1;
    }

    public Integer getTestInt2() {
        return testInt2;
    }

    public void setTestInt2(Integer testInt2) {
        this.testInt2 = testInt2;
    }

    public float getTestFloat1() {
        return testFloat1;
    }

    public void setTestFloat1(float testFloat1) {
        this.testFloat1 = testFloat1;
    }

    public Float getTestFloat2() {
        return testFloat2;
    }

    public void setTestFloat2(Float testFloat2) {
        this.testFloat2 = testFloat2;
    }

    public String getTestID() {
        return testID;
    }

    public void setTestID(String testID) {
        this.testID = testID;
    }

}

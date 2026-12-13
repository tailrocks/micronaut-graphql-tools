package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class CountInput {

    private int total = 7;
    private boolean flag;
    private String label = "default";

    public int getTotal() {
        return total;
    }

    public void setTotal(int total) {
        this.total = total;
    }

    public boolean isFlag() {
        return flag;
    }

    public void setFlag(boolean flag) {
        this.flag = flag;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

}

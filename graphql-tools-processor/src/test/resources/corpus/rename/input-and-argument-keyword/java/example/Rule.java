package example;

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class Rule {

    private String caseValue;
    private String title;

    @GraphQLField("case")
    public String getCaseValue() {
        return caseValue;
    }

    @GraphQLField("case")
    public void setCaseValue(String caseValue) {
        this.caseValue = caseValue;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

}

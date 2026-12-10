package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class RefundModel implements PayGraph {

    private String reason;

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

}

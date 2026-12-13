package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import io.micronaut.graphql.tools.input.ArgumentValue;

@GraphQLInput
public class SharedW {

    private ArgumentValue<String> name;
    private ArgumentValue<String> email;

    public ArgumentValue<String> getName() {
        return name;
    }

    public void setName(ArgumentValue<String> name) {
        this.name = name;
    }

    public ArgumentValue<String> getEmail() {
        return email;
    }

    public void setEmail(ArgumentValue<String> email) {
        this.email = email;
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import io.micronaut.graphql.tools.input.ArgumentValue;

@GraphQLInput
public class UnmappedWrapperInput {

    private String label;
    private ArgumentValue<String> note = ArgumentValue.ofNullable("kept");

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public ArgumentValue<String> getNote() {
        return note;
    }

    public void setNote(ArgumentValue<String> note) {
        this.note = note;
    }

}

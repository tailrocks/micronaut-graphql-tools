package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(IntrospectedNote.class)
public class IntrospectedNoteImpl implements IntrospectedNote {
    public String getText() {
        return "written";
    }
}

package example;

import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@Introspected
@GraphQLType(name = "Tag")
public interface TagEntity {

    String getId();

    String getLabel();

}

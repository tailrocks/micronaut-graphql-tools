package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class OrdM1 implements OrdUnionMarker {

    public String getOther() { return null; }

}

package example;

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;

@GraphQLClient(schema = "books")
public interface BookClient {

    @GraphQLOperation("TypeName")
    String typeName();

    @GraphQLOperation("WrongTypeName")
    int wrongTypeName();

    @GraphQLOperation("Schema")
    java.util.Map<String, Object> schema();

    @GraphQLOperation("WrongSchema")
    String wrongSchema();

    @GraphQLOperation("Type")
    java.util.Map<String, Object> type();

    @GraphQLOperation("WrongType")
    String wrongType();

    @GraphQLOperation("WrongDataTypeName")
    Data wrongDataTypeName();

    @GraphQLOperation("IncludedTypeName")
    IncludedData includedTypeName();
}

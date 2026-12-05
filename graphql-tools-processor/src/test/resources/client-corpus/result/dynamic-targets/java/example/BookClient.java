package example;

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;

@GraphQLClient(schema = "books")
public interface BookClient {

    @GraphQLOperation("MapText")
    java.util.Map<String, Object> mapText();

    @GraphQLOperation("MapStatus")
    java.util.Map<String, Object> mapStatus();

    @GraphQLOperation("MapTexts")
    java.util.Map<String, Object> mapTexts();

    @GraphQLOperation("MapMoment")
    java.util.Map<String, Object> mapMoment();

    @GraphQLOperation("MapBook")
    java.util.Map<String, Object> mapBook();

    @GraphQLOperation("MapNode")
    java.util.Map<String, Object> mapNode();

    @GraphQLOperation("MapSearch")
    java.util.Map<String, Object> mapSearch();

    @GraphQLOperation("MapJson")
    java.util.Map<String, Object> mapJson();

    @GraphQLOperation("ObjectText")
    Object objectText();

    @GraphQLOperation("ObjectArrayText")
    Object[] objectArrayText();

    @GraphQLOperation("ObjectTexts")
    Object objectTexts();

    @GraphQLOperation("ObjectArrayData")
    Object[] objectArrayData();
}

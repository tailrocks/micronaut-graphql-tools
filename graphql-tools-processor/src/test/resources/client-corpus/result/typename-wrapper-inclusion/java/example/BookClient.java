package example;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;

@GraphQLClient(schema = "books")
public interface BookClient {

    @GraphQLOperation("WrapperObject")
    java.util.List<ObjectWrapped> wrapperObject();

    @GraphQLOperation("WrapperArray")
    java.util.List<ArrayWrapped> wrapperArray();
}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.WRAPPER_OBJECT, property = "__typename")
record ObjectWrapped() {
}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.WRAPPER_ARRAY, property = "__typename")
record ArrayWrapped() {
}

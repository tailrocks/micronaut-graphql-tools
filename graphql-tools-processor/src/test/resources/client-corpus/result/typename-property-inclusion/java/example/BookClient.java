package example;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;

@GraphQLClient(schema = "books")
public interface BookClient {

    @GraphQLOperation("Property")
    java.util.List<PropertyTyped> property();

    @GraphQLOperation("Existing")
    java.util.List<ExistingTyped> existing();
}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "__typename")
record PropertyTyped() {
}

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "__typename")
record ExistingTyped() {
}

package example;

import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@Introspected
@GraphQLType
public record Receipt(String code) implements Payload {
}

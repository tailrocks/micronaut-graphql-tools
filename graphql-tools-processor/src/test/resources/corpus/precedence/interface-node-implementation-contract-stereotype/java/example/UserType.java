package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
@GraphQLType(value = Node.class, name = "User")
public @interface UserType {
}

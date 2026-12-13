package example;

import graphql.scalars.ExtendedScalars;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import jakarta.inject.Singleton;

import java.time.OffsetDateTime;

/** The scalar LocalDate is mapped by the scalars module; DateTime is not one of its scalars. */
@Factory
public class ScalarFactory {

    @Bean
    @Singleton
    GraphQLScalarMapping dateTime() {
        return GraphQLScalarMapping.of(ExtendedScalars.DateTime, OffsetDateTime.class);
    }

}

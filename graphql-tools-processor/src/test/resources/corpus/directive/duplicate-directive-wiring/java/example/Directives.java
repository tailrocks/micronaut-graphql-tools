package example;

import graphql.schema.idl.SchemaDirectiveWiring;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.graphql.tools.directive.SchemaDirective;
import jakarta.inject.Singleton;

@Factory
public class Directives {

    public static class NoOp implements SchemaDirectiveWiring {
    }

    @Bean
    @Singleton
    public SchemaDirective upper() {
        return SchemaDirective.named("upper", new NoOp());
    }

    @Bean
    @Singleton
    public SchemaDirective anotherUpper() {
        return SchemaDirective.named("upper", new NoOp());
    }

}

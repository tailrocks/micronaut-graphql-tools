package example;

import graphql.GraphQL;
import graphql.Scalars;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.EachBean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Primary;
import jakarta.inject.Singleton;

@Factory
public class Selection {

    static GraphQLSchema schema(String label) {
        return GraphQLSchema.newSchema().query(GraphQLObjectType.newObject().name(label)
                .field(field -> field.name("x").type(Scalars.GraphQLString)).build()).build();
    }

    static GraphQL engine(String label) {
        return GraphQL.newGraphQL(schema(label)).build();
    }

    @Bean
    @Singleton
    @Primary
    GraphQL graphQL() {
        return engine("primary");
    }

    @Bean
    @EachBean(GraphQLInvocation.class)
    GraphQL template(GraphQLInvocation invocation) {
        return engine("template");
    }
}

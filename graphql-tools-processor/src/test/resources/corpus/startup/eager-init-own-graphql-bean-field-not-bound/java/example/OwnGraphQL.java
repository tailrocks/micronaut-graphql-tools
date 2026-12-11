package example;

import graphql.GraphQL;
import graphql.Scalars;
import graphql.schema.FieldCoordinates;
import graphql.schema.GraphQLCodeRegistry;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.StaticDataFetcher;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import jakarta.inject.Singleton;

@Factory
public class OwnGraphQL {

    @Bean
    @Singleton
    GraphQL graphQL() {
        GraphQLSchema schema = GraphQLSchema.newSchema()
                .query(GraphQLObjectType.newObject().name("Query")
                        .field(field -> field.name("hello").type(Scalars.GraphQLString)).build())
                .codeRegistry(GraphQLCodeRegistry.newCodeRegistry()
                        .dataFetcher(FieldCoordinates.coordinates("Query", "hello"), new StaticDataFetcher("own")).build())
                .build();
        return GraphQL.newGraphQL(schema).build();
    }

}

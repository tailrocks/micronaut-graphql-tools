package example

import graphql.schema.GraphQLSchema
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.customizer.GraphQLSchemaCustomizer
import jakarta.inject.Singleton

@Factory
class SchemaCustomizerFactory {

    @Singleton
    fun description(): GraphQLSchemaCustomizer = GraphQLSchemaCustomizer { schema ->
        schema.transform { builder ->
            builder.query(schema.queryType.transform { query -> query.description("Customized at build time") })
        }
    }

    @Requires(env = ["schema-export-test"])
    @Singleton
    fun environmentMarker(): GraphQLSchemaCustomizer = GraphQLSchemaCustomizer { schema ->
        val greeting = schema.queryType.getFieldDefinition("greeting")
            .transform { field -> field.description("Environment customizer active") }
        schema.transform { builder ->
            builder.query(schema.queryType.transform { query -> query.field(greeting) })
        }
    }
}

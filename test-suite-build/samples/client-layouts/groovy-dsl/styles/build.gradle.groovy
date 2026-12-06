// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
import io.micronaut.graphql.tools.gradle.options.client.ClientStyle
// end::imports[]

// tag::styles[]
graphqlTools {
    codegen('legacy') {
        mode = Mode.CLIENT
        client {
            style = ClientStyle.APOLLO_LEGACY
        }
        packageName = 'example.legacy'
    }
    codegen('records') {
        mode = Mode.CLIENT
        packageName = 'example.records'
        publishTypeMappings = false   // the same schema maps types to different classes in each package
    }
}
// end::styles[]

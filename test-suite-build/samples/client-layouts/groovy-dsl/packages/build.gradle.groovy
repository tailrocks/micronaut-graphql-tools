// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
import io.micronaut.graphql.tools.gradle.options.client.ClientPackageLayout
import io.micronaut.graphql.tools.gradle.options.client.ClientStyle
import io.micronaut.graphql.tools.gradle.options.client.OperationPackages
// end::imports[]

// tag::packages[]
graphqlTools {
    codegen('flat') {
        mode = Mode.CLIENT
        client {
            style = ClientStyle.APOLLO_LEGACY
        }
        packageName = 'example.flat'
        modelPackage = 'example.flat'
    }
    codegen('split') {
        mode = Mode.CLIENT
        client {
            style = ClientStyle.APOLLO_LEGACY
            packageLayout = ClientPackageLayout.SPLIT   // the inputs and enums in example.split.type, the fragments in example.split.fragment
            operationPackages = OperationPackages.SOURCE    // query/FindBook.graphql gives example.split.query.FindBookQuery
        }
        packageName = 'example.split'
        modelPackage = 'example.split'
        publishTypeMappings = false          // the same schema maps types to different classes in each package
    }
}
// end::packages[]

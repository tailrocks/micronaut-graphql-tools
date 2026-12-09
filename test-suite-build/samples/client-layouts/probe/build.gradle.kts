// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
import io.micronaut.graphql.tools.gradle.options.client.ClientPackageLayout
import io.micronaut.graphql.tools.gradle.options.client.ClientStyle
import io.micronaut.graphql.tools.gradle.options.client.ScalarWireForm
// end::imports[]

// tag::probe[]
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        client {
            style = ClientStyle.APOLLO_LEGACY
            packageLayout = ClientPackageLayout.SPLIT
            typePackage = "example.probe.type"
        }
        packageName = "example.probe"
        modelPackage = "example.probe"
        scalars {
            register("ProbeScalar") {
                type = "java.time.LocalDate"
                wireForm = ScalarWireForm.STRING
            }
        }
    }
}
// end::probe[]

// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
import io.micronaut.graphql.tools.gradle.options.client.ScalarWireForm
// end::imports[]

// tag::scalars[]
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = 'example.books'
        scalars {
            Big {
                type = 'java.lang.Long'
                wireForm = ScalarWireForm.STRING
            }
        }
    }
}
// end::scalars[]

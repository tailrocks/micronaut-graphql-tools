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
            // tag::big[]
            Big {
                type = 'java.lang.Long'
                wireForm = ScalarWireForm.STRING
            }
            // end::big[]
            // tag::dates[]
            Instant {
                type = 'java.time.Instant'
                wireForm = ScalarWireForm.STRING
            }
            DateTime {
                type = 'java.time.LocalDateTime'
                wireForm = ScalarWireForm.UTC_INSTANT
            }
            // end::dates[]
        }
    }
}
// end::scalars[]

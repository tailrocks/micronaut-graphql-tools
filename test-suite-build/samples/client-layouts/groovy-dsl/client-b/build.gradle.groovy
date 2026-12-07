// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
// end::imports[]

// tag::canonical[]
// client-a/build.gradle, and the same in client-b with another packageName
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = 'example.b'
        schemaDirs.from(rootProject.file('canonical/schema'))
        client {
            operations {
                dirs.from(rootProject.file('canonical/operations'))
            }
        }
    }
}
// end::canonical[]

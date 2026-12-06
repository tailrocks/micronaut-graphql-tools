// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
// end::imports[]

// tag::units[]
graphqlTools {
    codegen('catalog') {
        mode = Mode.CLIENT
        packageName = 'example.catalog'
        schemaDirs.from('src/main/graphql/shared-schema')
        client {
            operations {
                dirs.from('src/main/graphql/client/catalog')
            }
        }
    }
    codegen('inventory') {
        mode = Mode.CLIENT
        packageName = 'example.inventory'
        schemaDirs.from('src/main/graphql/client/inventory')   // the operations are in the schema directory
    }
    codegen('reports') {
        mode = Mode.CLIENT
        packageName = 'example.reports'
        schemaDirs.from('src/main/graphql/shared-schema')      // the schema of the catalog, other operations
        client {
            operations {
                dirs.from('src/main/graphql/client/reports')
            }
        }
        publishTypeMappings = false // the shared schema generates different classes in example.reports
    }
}
// end::units[]

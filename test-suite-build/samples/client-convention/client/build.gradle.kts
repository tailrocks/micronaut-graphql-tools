// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Compatibility
// end::imports[]

// tag::convention[]
plugins {
    id("io.micronaut.graphql.tools.client")
}

graphqlTools {
    codegen {
        packageName = "example.books"
        // optional: the options of a generated-types client, as defaults that any option set here overrides
        compatibility = Compatibility.GENERATED_TYPES_CLIENT
    }
}

dependencies {
    // the module declares what Micronaut Serialization needs to compile the generated types: its processor, and its Jackson module for the
    // annotations; the application that runs the client brings the implementation
    annotationProcessor("io.micronaut:micronaut-inject-java")
    annotationProcessor("io.micronaut.serde:micronaut-serde-processor")
    compileOnly("io.micronaut.serde:micronaut-serde-jackson")
}
// end::convention[]

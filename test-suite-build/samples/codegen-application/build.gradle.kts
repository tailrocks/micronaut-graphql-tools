// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Language
// end::imports[]

// tag::plugin[]
plugins {
    java
    application
    id("io.micronaut.graphql.tools")
}
// end::plugin[]

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

application {
    mainClass.set("example.library.Application")
}

// tag::dependencies[]
dependencies {
    implementation(platform("io.micronaut.platform:micronaut-platform:4.10.25"))
    implementation(platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:1.0.0-SNAPSHOT"))
    annotationProcessor(platform("io.micronaut.platform:micronaut-platform:4.10.25"))
    annotationProcessor(platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:1.0.0-SNAPSHOT"))
    implementation("io.micronaut.graphql.tools:micronaut-graphql-tools")
    annotationProcessor("io.micronaut:micronaut-inject-java")
    annotationProcessor("io.micronaut.graphql.tools:micronaut-graphql-tools-processor")
    runtimeOnly("io.micronaut.serde:micronaut-serde-jackson")
}
// end::dependencies[]

// tag::codegen[]
graphqlTools {
    codegen {
        language = Language.JAVA   // the default; Language.KOTLIN and Language.GROOVY write the other languages
        packageName = "example.generated"
    }
}
// end::codegen[]

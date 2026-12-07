// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
// end::imports[]

// tag::plugins[]
plugins {
    java
    alias(libs.plugins.graphql.tools)
}
// end::plugins[]

java {
    sourceCompatibility = JavaVersion.toVersion("21")
    targetCompatibility = JavaVersion.toVersion("21")
}

// tag::dependencies[]
dependencies {
    implementation(platform(libs.graphql.tools.bom))
    annotationProcessor(platform(libs.graphql.tools.bom))
    // tag::others[]
    implementation(platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty("micronautPlatformVersion").get()}"))
    annotationProcessor(platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty("micronautPlatformVersion").get()}"))
    annotationProcessor("io.micronaut:micronaut-inject-java")
    annotationProcessor("io.micronaut.serde:micronaut-serde-processor")
    implementation("io.micronaut.serde:micronaut-serde-jackson")
    // end::others[]
}
// end::dependencies[]

graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = "example.catalog"
        schemaDirs = files("src/main/graphql")
    }
}

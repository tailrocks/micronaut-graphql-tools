// tag::app[]
plugins {
    java
}

dependencies {
    // the client library comes with this dependency: the module declares it as an api dependency
    implementation(project(":client"))
    // the application brings the implementation of Micronaut Serialization
    runtimeOnly("io.micronaut.serde:micronaut-serde-jackson")
}
// end::app[]

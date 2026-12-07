plugins {
    id("io.micronaut.graphql.tools") apply false
}

subprojects {
    apply(plugin = "java")
    apply(plugin = "io.micronaut.graphql.tools")

    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.toVersion("21")
        targetCompatibility = JavaVersion.toVersion("21")
    }

    dependencies {
        val micronautPlatform = platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty("micronautPlatformVersion").get()}")
        val graphqlToolsBom = platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:${providers.gradleProperty("graphqlToolsVersion").get()}")
        add("implementation", micronautPlatform)
        add("implementation", graphqlToolsBom)
        add("annotationProcessor", micronautPlatform)
        add("annotationProcessor", graphqlToolsBom)
        add("annotationProcessor", "io.micronaut:micronaut-inject-java")
        add("annotationProcessor", "io.micronaut.serde:micronaut-serde-processor")
        add("implementation", "io.micronaut.serde:micronaut-serde-jackson")
    }
}

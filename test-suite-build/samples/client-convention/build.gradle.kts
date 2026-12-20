subprojects {
    plugins.withId("java") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.toVersion("25")
            targetCompatibility = JavaVersion.toVersion("25")
        }
        dependencies {
            val micronautPlatform = platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty("micronautPlatformVersion").get()}")
            add("implementation", micronautPlatform)
            add("annotationProcessor", micronautPlatform)
        }
    }
}

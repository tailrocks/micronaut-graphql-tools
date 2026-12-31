// Runs the tests of a module on the other ends of the Micronaut core range that its consumers have. The build compiles and tests on the core
// of `micronaut-platform`; the same test classes run again on a class path whose io.micronaut modules are at the floor that the published
// metadata requires (`micronaut-core-floor`; a floor below what the code needs fails with a NoSuchMethodError) and at the newest core of the
// next minor line (`micronaut-core-latest`).
plugins {
    `java-library`
}

val catalog = versionCatalogs.named("libs")

mapOf("Floor" to "micronaut-core-floor", "Latest" to "micronaut-core-latest").forEach { (line, key) ->
    val core = catalog.findVersion(key).get().requiredVersion
    val runtime = configurations.register("core${line}TestRuntimeClasspath") {
        description = "The test runtime class path with the io.micronaut modules at Micronaut core $core."
        isCanBeConsumed = false
        isCanBeResolved = true
        extendsFrom(configurations.getByName("testRuntimeClasspath"))
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        }
        resolutionStrategy.eachDependency {
            if (requested.group == "io.micronaut") {
                useVersion(core)
                because("a consumer on this Micronaut core runs the module on it")
            }
        }
    }
    val testOnCore = tasks.register<Test>("testOnCore$line") {
        description = "Runs the tests of this module on Micronaut core $core."
        group = "verification"
        val test = project.the<SourceSetContainer>()["test"]
        val main = project.the<SourceSetContainer>()["main"]
        testClassesDirs = test.output.classesDirs
        classpath = files(test.output, main.output, runtime)
        shouldRunAfter(tasks.named("test"))
    }
    tasks.named("check") {
        dependsOn(testOnCore)
    }
}

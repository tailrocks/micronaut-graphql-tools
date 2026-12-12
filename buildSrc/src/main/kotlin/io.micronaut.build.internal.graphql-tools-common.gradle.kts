plugins {
    id("io.micronaut.build.internal.graphql-tools-compatibility")
    id("io.micronaut.build.internal.graphql-tools-api-snapshot")
}

// The configuration that every published module shares. A convention plugin applies a Micronaut module plugin first, then this one:
// io.micronaut.build.internal.graphql-tools-module for a module that uses Micronaut injection, and
// io.micronaut.build.internal.graphql-tools-plain-module for one that does not.

// The quality plugin checks the headers of src/main only; the license plugin checks the test sources.
extra["licenseSourceSets"] = "test"
pluginManager.apply("io.micronaut.build.internal.graphql-tools-license")

// micronaut-build 7.6.6 sets only sourceCompatibility and targetCompatibility from micronautBuild.javaVersion
// (default 17). Set `release` too, so the shipped modules cannot use APIs newer than that Java version.
tasks.withType<JavaCompile>().configureEach {
    val micronautBuild = project.extensions.getByType<io.micronaut.build.MicronautBuildExtension>()
    options.release = provider { micronautBuild.javaVersion.get().toInt() }
}

// micronaut-build 7.6.6 sets maxErrors = 1 and maxWarnings = 10 on the checkstyle extension, and Gradle fails a checkstyle task
// only when the error count is above maxErrors, so a single error passed silently. Any error now fails checkstyleMain and
// checkstyleTest; warnings keep the plugin limit of 10. The Micronaut plugin sets its values and disables checkstyleTest in an
// afterEvaluate block registered when it applies the checkstyle plugin; this block is registered later, so it runs after and wins.
afterEvaluate {
    extensions.findByType<org.gradle.api.plugins.quality.CheckstyleExtension>()?.maxErrors = 0
    tasks.named("checkstyleTest") { enabled = true }
}

val libs = versionCatalogs.named("libs")

// logback and JUnit are managed by the Micronaut platform BOM, which the core BOM behind `mn` is not: tests only, so that
// nothing published changes.
dependencies {
    "testImplementation"(platform(libs.findLibrary("micronaut-platform").get()))
}

// Gradle 9 does not put junit-platform-launcher on the test runtime classpath by itself.
dependencies {
    "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

// The Micronaut BOMs manage Groovy 4.0.28, which cannot read JDK 27 class files; 4.0.33 is the newest 4.0.x.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.apache.groovy") {
            useVersion(libs.findVersion("groovy").get().requiredVersion)
            because("Groovy 4.0.33 reads JDK 27 class files; the BOM's 4.0.28 does not")
        }
    }
}

// What a consumer sees of the Micronaut core line (#1505). micronaut-build 7.6.6 makes `implementation` extend its `globalBoms`
// configuration, which holds platform(io.micronaut:micronaut-core-bom:<micronaut>), so `runtimeElements` published the BOM as a platform
// dependency (and the POM imported it): a consumer on an older core got every io.micronaut module lifted to this build's version, also
// the modules that the library does not use. And versionMapping resolves the published versions from `runtimeClasspath`, which pins
// the core line of this build.
// The BOM stays on the classpaths of this build, so the compilation and the tests run on the `micronaut` version of the catalog, and
// leaves the published variants. The published versions of the io.micronaut modules come from a resolution that has the floor
// of the core line (`micronaut-core-floor`) in place of the BOM: each such dependency requires the floor, and a consumer's own
// version wins when it is newer.
val globalBoms = configurations.named("globalBoms")
configurations.named("implementation") {
    setExtendsFrom(extendsFrom.filter { it.name != "globalBoms" })
}
extensions.getByType<SourceSetContainer>().configureEach {
    configurations.named(compileClasspathConfigurationName) { extendsFrom(globalBoms.get()) }
    configurations.named(runtimeClasspathConfigurationName) { extendsFrom(globalBoms.get()) }
}

val micronautCoreFloor = libs.findVersion("micronaut-core-floor").get().requiredVersion
val publishedRuntimeClasspath = configurations.register("publishedRuntimeClasspath") {
    description = "Resolves the runtime dependencies of the published modules with the io.micronaut modules at the floor of the core line, for the published versions."
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(configurations.getByName("implementation"), configurations.getByName("runtimeOnly"))
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
    }
    resolutionStrategy.eachDependency {
        if (requested.group == "io.micronaut") {
            useVersion(micronautCoreFloor)
            because("the published modules require the floor of the Micronaut core line")
        }
    }
}
pluginManager.withPlugin("maven-publish") {
    extensions.getByType<PublishingExtension>().publications.withType<MavenPublication>().matching { it.name == "maven" }.configureEach {
        versionMapping {
            usage("java-api") { fromResolutionOf(publishedRuntimeClasspath.name) }
            usage("java-runtime") { fromResolutionOf(publishedRuntimeClasspath.name) }
        }
    }
}

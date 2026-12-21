plugins {
    id("io.micronaut.build.internal.graphql-tools-plain-module")
    `java-gradle-plugin`
}

// The Gradle plugin of the code generator (#204): a thin adapter that maps the `graphqlTools { codegen { } }` extension onto the
// options of the generator and runs the generator in an isolated worker. The generator is compile-only here: it is resolved from
// the `graphqlToolsCodegenClasspath` configuration of the project that applies the plugin, so it is never on the build-script
// classpath or on the application's classpath. The plugin compiles to Java 25 bytecode against the Gradle API of the wrapper and
// is exercised on Gradle 9.1, the lowest Gradle that runs on JDK 25, by the TestKit scenarios.
dependencies {
    compileOnly(mn.micronaut.core)
    compileOnly(project(":micronaut-graphql-tools-codegen"))

    testImplementation(project(":micronaut-graphql-tools-codegen"))
    // Gradle compiles and runs these tests on its embedded Groovy 4: the Spock build for Groovy 4, strictly, because the platform manages the Groovy 5 build
    testImplementation(libs.spock.core.groovy4)
    testRuntimeOnly(mnLogging.logback.classic)
}

tasks.named<Test>("test") {
    systemProperty("plugin.version", project.version.toString())
    // the option reference of the guide, whose default column the conventions are checked against
    val optionsPage = rootProject.layout.projectDirectory.file("src/main/docs/guide/codegen/generatorOptions.adoc")
    inputs.file(optionsPage).withPathSensitivity(PathSensitivity.NONE).withPropertyName("optionsPage")
    systemProperty("plugin.options-page", optionsPage.asFile.absolutePath)
}

val functionalTest = sourceSets.create("functionalTest")
configurations[functionalTest.implementationConfigurationName].extendsFrom(configurations.testImplementation.get())
configurations[functionalTest.runtimeOnlyConfigurationName].extendsFrom(configurations.testRuntimeOnly.get())

dependencies {
    "functionalTestImplementation"("org.junit.jupiter:junit-jupiter-api")
}

gradlePlugin {
    testSourceSets(sourceSets.test.get(), functionalTest)
    plugins {
        register("graphqlTools") {
            id = "io.micronaut.graphql.tools"
            implementationClass = "io.micronaut.graphql.tools.gradle.GraphQLToolsPlugin"
            displayName = "Micronaut GraphQL Tools"
            description = "Generates Java, Kotlin or Groovy sources from GraphQL schema files and wires the compile-time checks."
        }
        register("graphqlToolsClient") {
            id = "io.micronaut.graphql.tools.client"
            implementationClass = "io.micronaut.graphql.tools.gradle.ClientConventionPlugin"
            displayName = "Micronaut GraphQL Tools client"
            description = "Sets up a module that only generates a GraphQL client: the client mode, the client library as an api dependency and the BOM."
        }
    }
}

// The plugin's own version is the default version of the generator: a build-time resource, so that the two cannot drift apart.
val pluginVersionDir = layout.buildDirectory.dir("generated/resources/plugin-version")
val generatePluginVersion = tasks.register("generatePluginVersion") {
    description = "Writes the version of this build to a resource that the plugin reads."
    val version = project.version.toString()
    val output = pluginVersionDir.map { it.file("io/micronaut/graphql/tools/gradle/plugin-version.properties") }
    inputs.property("version", version)
    outputs.file(output)
    doLast {
        output.get().asFile.apply {
            parentFile.mkdirs()
            writeText("version=$version\n")
        }
    }
}
sourceSets.main {
    resources.srcDir(pluginVersionDir)
}
tasks.processResources {
    dependsOn(generatePluginVersion)
}
tasks.withType<Jar>().configureEach {
    dependsOn(generatePluginVersion)
}

// java-gradle-plugin adds a `pluginMaven` publication of the same artifact as the `maven` publication of the module convention.
// Only `maven` is published; the marker publication of the plugin id stays.
tasks.withType<PublishToMavenRepository>().configureEach { onlyIf { publication.name != "pluginMaven" } }
tasks.withType<PublishToMavenLocal>().configureEach { onlyIf { publication.name != "pluginMaven" } }

// TestKit scenarios (#204): they build real projects on Gradle 9.1 and on the current 9.x, so they run in their own task that
// `check` does not run; the CI job `build tools` runs it. The generator is published to the build repository of the root project
// and the scenarios resolve it from there, as an application does.
// The Kotlin and KSP versions of the scenarios are the ones of the root build, so that a bump moves them.
fun pluginPin(id: String): String =
    Regex("""id\("${Regex.escape(id)}"\) version "([^"]+)"""")
        .find(rootProject.file("build.gradle.kts").readText())?.groupValues?.get(1)
        ?: throw GradleException("The root build.gradle.kts has no version for the plugin $id")

val functionalTestRepository = rootProject.layout.buildDirectory.dir("repo")
// The lowest Gradle that runs on JDK 25, which Micronaut 5 and this generator need; Gradle 8.14 does not run on it.
val lowestGradle = "9.1.0"

tasks.register<Test>("functionalTest") {
    description = "Builds sample projects with Gradle TestKit on the lowest and the current Gradle."
    group = "verification"
    testClassesDirs = functionalTest.output.classesDirs
    classpath = functionalTest.runtimeClasspath
    useJUnitPlatform()
    // One test JVM and no parallel classes: the scenarios share the TestKit user home (the daemons and the dependency cache) and the
    // generator repository, so they run one after the other.
    maxParallelForks = 1
    systemProperty("junit.jupiter.execution.parallel.enabled", "false")
    // every module that a scenario resolves from the build repository: the generator, the plugin, and the library, its processor (with
    // the binding rules it depends on), the client and the BOM. The task publishes them itself, so it runs on its own (the CI leg `plugin`).
    dependsOn(listOf(":micronaut-graphql-tools", ":micronaut-graphql-tools-binding", ":micronaut-graphql-tools-processor", ":micronaut-graphql-tools-bom",
        ":micronaut-graphql-tools-client", ":micronaut-graphql-tools-codegen").map { "$it:publishAllPublicationsToBuildRepository" })
    dependsOn("publishAllPublicationsToBuildRepository")
    inputs.dir(functionalTestRepository).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("repository")
    systemProperty("plugin.repository", functionalTestRepository.get().asFile.absolutePath)
    systemProperty("plugin.version", project.version.toString())
    systemProperty("plugin.repository-root", rootProject.projectDir.absolutePath)
    systemProperty("plugin.lowest-gradle", lowestGradle)
    systemProperty("plugin.current-gradle", gradle.gradleVersion)
    systemProperty("plugin.gradle-user-home", gradle.gradleUserHomeDir.absolutePath)
    systemProperty("plugin.kotlin", pluginPin("org.jetbrains.kotlin.jvm"))
    systemProperty("plugin.ksp", pluginPin("com.google.devtools.ksp"))
    systemProperty("plugin.micronaut-platform", libs.versions.micronaut.platform.get())
    systemProperty("plugin.groovy", libs.versions.groovy.get())
    // the root build's download retry settings, which each scenario repeats in its gradle.properties (the root's file is not read there)
    systemProperty("plugin.plugin-repositories", io.micronaut.graphql.tools.nestedbuild.NestedBuildProperties.pluginRepositoriesProperty())
    systemProperty("plugin.download-retry", io.micronaut.graphql.tools.nestedbuild.NestedBuildProperties.downloadRetryProperty(rootProject.file("gradle.properties").readText()))
    // the client scenarios resolve the client library that the generated client code uses, and the convention plugin imports the BOM
    dependsOn(":micronaut-graphql-tools-client:publishAllPublicationsToBuildRepository",
        ":micronaut-graphql-tools-bom:publishAllPublicationsToBuildRepository")
    outputs.upToDateWhen { false }
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

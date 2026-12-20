import org.gradle.process.CommandLineArgumentProvider
import org.gradle.process.ExecOperations
import javax.inject.Inject

// The generated client models of an example suite. The suite applies this script after it has created the source set `serdeTest` and
// the generator runs for five clients of one server: `current` reads the schema of the application (with the generated
// `@GraphQLClient` interface, which the compile-time checks verify against the same schema) and `older` reads a schema that lacks one enum constant,
// one union member and one error type of the server, so the replies of the real server hold values that the generated models do not know. `legacy` and `legacyOlder` are the same two clients in the style APOLLO_LEGACY, and `layout` is the first client in that style with the package layout of #1002.
// The generator stamp (`META-INF/micronaut-graphql-tools/codegen.properties`) is not wired into the suite: the resources of `serdeTest` hold a stamp of an
// older version on purpose, which GeneratorVersionTest reads, and it lists the package of the `current` models, which StampedClientTest reads next to the stamp that the generator wrote for them. The sources of all clients are Java in every suite: the Kotlin and the Groovy suite compile them with javac and call them from their own language.

abstract class GenerateClientModels : DefaultTask() {

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val schemaDirectory: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val operationDirectory: DirectoryProperty

    @get:Input
    abstract val options: ListProperty<String>

    @get:Classpath
    abstract val generatorClasspath: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val launcher: RegularFileProperty

    @get:OutputDirectory
    abstract val sourcesDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val resourcesDirectory: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun generate() {
        sourcesDirectory.get().asFile.deleteRecursively()
        resourcesDirectory.get().asFile.deleteRecursively()
        sourcesDirectory.get().asFile.mkdirs()
        resourcesDirectory.get().asFile.mkdirs()
        execOperations.javaexec {
            classpath = generatorClasspath
            mainClass.set(launcher.get().asFile.absolutePath)
            args(listOf(schemaDirectory.get().asFile.absolutePath, operationDirectory.get().asFile.absolutePath,
                sourcesDirectory.get().asFile.absolutePath, resourcesDirectory.get().asFile.absolutePath) + options.get())
        }
    }
}

val clientModelsDir = rootProject.layout.projectDirectory.dir("config/client-models")
val clientCodegen: Configuration = configurations.create("clientCodegen") {
    isCanBeConsumed = false
    isCanBeResolved = true
}
dependencies {
    clientCodegen(project(":micronaut-graphql-tools-codegen"))
}

val serdeTestSet = the<SourceSetContainer>().getByName("serdeTest")
val baseOptions = listOf("mode=CLIENT", "generatedAnnotation=javax.annotation.processing.Generated")

fun registerGeneration(name: String, schema: Directory, operations: Directory, options: List<String>): TaskProvider<GenerateClientModels> {
    val task = tasks.register<GenerateClientModels>("generate${name.replaceFirstChar { it.uppercase() }}ClientModels") {
        description = "Generates the Java client models of the $name client."
        group = "build"
        schemaDirectory.set(schema)
        operationDirectory.set(operations)
        this.options.set(baseOptions + options)
        generatorClasspath.from(clientCodegen)
        launcher.set(clientModelsDir.file("GenerateClientModels.java"))
        sourcesDirectory.set(layout.buildDirectory.dir("generated/clientModels/$name/java"))
        resourcesDirectory.set(layout.buildDirectory.dir("generated/clientModels/$name/resources"))
    }
    serdeTestSet.java.srcDir(task.flatMap { it.sourcesDirectory })
    return task
}

val currentGeneration = registerGeneration("current", layout.projectDirectory.dir("src/main/resources"), clientModelsDir.dir("operations/current"),
    listOf("packageName=example.codegen.current", "generateInterface=true", "clientInterface=GeneratedClient", "clientId=generated", "clientSchema=server",
        "generateClientClass=true", "clientClass=GeneratedOperations"))
// The stamp that the generator wrote for the `current` client, which StampedClientTest feeds to a client without a mapper: the JVM test tasks of
// `serdeTest` get the directory that holds it. A native image has no such directory, so the test skips there.
tasks.withType<Test>().configureEach {
    if (name.startsWith("serdeTest")) {
        val generatedResources = currentGeneration.flatMap { it.resourcesDirectory }
        inputs.dir(generatedResources).withPropertyName("generatedStamp").withPathSensitivity(PathSensitivity.RELATIVE)
        jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dgraphql.test.generated-stamp=${generatedResources.get().asFile.absolutePath}") })
    }
}
registerGeneration("older", clientModelsDir.dir("schema-older"), clientModelsDir.dir("operations/older"),
    listOf("packageName=example.codegen.older"))
// The same two clients in the style APOLLO_LEGACY: the result types are nested in the request classes and read through accessors
registerGeneration("legacy", layout.projectDirectory.dir("src/main/resources"), clientModelsDir.dir("operations/legacy"),
    listOf("packageName=example.codegen.legacy", "clientStyle=APOLLO_LEGACY", "generateInterface=true", "clientInterface=LegacyClient",
        "clientId=generated", "clientSchema=server", "typeMappings.Locale=java.util.Locale", "scalarCodecs.Locale=example.codegen.LocaleTagCodec"))
// The first client again with the package layout of the legacy style (#1002): the request classes in the packages of the directories of their documents,
// the inputs and enums in a type package and the fragments in a fragment package. Its package is not under example.codegen, so the shared manifest of the
// generated models does not list it.
registerGeneration("layout", layout.projectDirectory.dir("src/main/resources"), clientModelsDir.dir("operations/layout"),
    listOf("packageName=example.layout", "modelPackage=example.layout", "clientStyle=APOLLO_LEGACY", "clientPackageLayout=SPLIT", "operationPackages=SOURCE"))
// A branching graph of fragments (#1010): outside example.codegen, so the shared manifest of the generated models does not list it
registerGeneration("branching", layout.projectDirectory.dir("src/main/resources"), clientModelsDir.dir("operations/branching"),
    listOf("packageName=example.branching", "clientStyle=APOLLO_LEGACY"))
registerGeneration("legacyOlder", clientModelsDir.dir("schema-older"), clientModelsDir.dir("operations/older"),
    listOf("packageName=example.codegen.legacyolder", "clientStyle=APOLLO_LEGACY"))

// InputValue readback fixture: the same schema and operation exercise the default and legacy model shapes in isolated packages.
val inputValueReadbackSchema = clientModelsDir.dir("schema-input-readback")
val inputValueReadbackOperations = clientModelsDir.dir("operations/input-readback")
registerGeneration("inputValueReadback", inputValueReadbackSchema, inputValueReadbackOperations,
    listOf("packageName=example.readback.standard", "typeMappings.ReadbackMonth=java.time.YearMonth", "scalarWireForms.ReadbackMonth=STRING"))
registerGeneration("inputValueReadbackLegacy", inputValueReadbackSchema, inputValueReadbackOperations,
    listOf("packageName=example.readback.legacy", "clientStyle=APOLLO_LEGACY", "typeMappings.ReadbackMonth=java.time.YearMonth",
        "scalarWireForms.ReadbackMonth=STRING"))

// The golden manifest of the generated models, shared by the three suites (GeneratedModelManifestTest)
serdeTestSet.resources.srcDir(clientModelsDir.dir("manifest"))

import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import javax.inject.Inject

// The drift test of an example suite (#291). The suite has a `src/driftFixture` source set with a class that drifts from the
// schema on purpose, compiled with the same processor and options as `main`. The task `driftFixtureTest` compiles it in a build of
// its own (a failing compile task fails the build that runs it, so it cannot be asserted from inside the same build) and passes
// only when that build fails in the expected task with the expected `[code] coordinate` line.
//
// The suite applies this script after it has created the source set and sets, on the project (`extra`):
//   driftCompileTask    the task of the build that compiles the fixture, for example `compileDriftFixtureJava`
//   driftFailingTask    the task the failure is reported for (KSP reports it for its own task)
//   driftInputs         the sources and the classpaths of the fixture, which the test task declares as inputs
//
// A suite can also set `unresolvedDirsCompileTask`, `unresolvedDirsInputs` and, when the failure is reported for another task (KSP),
// `unresolvedDirsFailingTask` (#1185): the fixture of that compile task is built
// with `-PgraphqlUnresolvedDir=schema` or `=client`, one directory option pointing nowhere, and the tasks `unresolvedSchemaDirTest`
// and `unresolvedClientDirTest` pass only when the build fails in that task with `[processor-schema-not-found]` or `[client-schema-missing]`.
//
// The task `driftWarningTest` asserts the warning of a reactive bean property on the same source set without the drifted class
// (the suite excludes it when the build runs with `-PdriftWarningsOnly`): the compilation must succeed and print each
// `warningLines` entry; the nested build passes `--rerun` for the processing and compile tasks of the fixture only, so an up to date compilation still prints them. A failing build is not used for it, because KSP prints no warning after an error of the same compile.

abstract class DriftFixtureTest : DefaultTask() {

    @get:Input
    abstract val compileTask: Property<String>

    @get:Input
    abstract val failingTask: Property<String>

    @get:Input
    abstract val expectedLine: Property<String>

    @get:Input
    abstract val expectFailure: Property<Boolean>

    @get:Input
    abstract val warningLines: ListProperty<String>

    @get:Input
    abstract val forwardedProperties: ListProperty<String>

    @get:Input
    abstract val fixtureArguments: ListProperty<String>

    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fixtureInputs: ConfigurableFileCollection

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun run() {
        val output = ByteArrayOutputStream()
        val root = rootDirectory.get().asFile
        val result = execOperations.exec {
            workingDir = root
            val rerunTasks = listOf(failingTask.get(), compileTask.get()).distinct().flatMap { listOf(it, "--rerun") }
            commandLine(listOf(root.resolve("gradlew").absolutePath) + rerunTasks + listOf("--no-build-cache", "--no-configuration-cache",
                "--console=plain", "--no-daemon") + forwardedProperties.get() + fixtureArguments.get())
            isIgnoreExitValue = true
            standardOutput = output
            errorOutput = output
        }
        val log = output.toString(Charsets.UTF_8)
        if (!expectFailure.get()) {
            if (result.exitValue != 0) {
                throw GradleException("The fixture must compile with its warnings, but ${compileTask.get()} failed.\n$log")
            }
            warningLines.get().firstOrNull { !log.contains(it) }?.let {
                throw GradleException("The compilation of ${compileTask.get()} does not print the warning '$it'.\n$log")
            }
            marker.get().asFile.apply { parentFile.mkdirs() }.writeText(warningLines.get().joinToString("\n") + "\n")
            return
        }
        if (result.exitValue == 0) {
            throw GradleException("The drift fixture compiled, but it must fail: ${compileTask.get()} did not fail.\n$log")
        }
        if (!log.contains("Execution failed for task '${failingTask.get()}'")) {
            throw GradleException("The build failed, but not in ${failingTask.get()}.\n$log")
        }
        if (!log.contains(expectedLine.get())) {
            throw GradleException("The failure of ${failingTask.get()} does not have the line '${expectedLine.get()}'.\n$log")
        }
        marker.get().asFile.apply { parentFile.mkdirs() }.writeText("${expectedLine.get()}\n")
    }
}

val driftCompileTask = project.extra["driftCompileTask"] as String
val driftFailingTask = project.extra["driftFailingTask"] as String

val driftFixtureTest = tasks.register<DriftFixtureTest>("driftFixtureTest") {
    description = "Asserts that the drift fixture fails the compilation with the expected [code] coordinate line."
    group = "verification"
    compileTask.set("${project.path}:$driftCompileTask")
    failingTask.set("${project.path}:$driftFailingTask")
    expectedLine.set("[argument-mismatch] Query.searchProfile")
    expectFailure.set(true)
    warningLines.set(emptyList<String>())
    forwardedProperties.set(gradle.startParameter.projectProperties.map { (name, value) -> "-P$name=$value" })
    fixtureArguments.set(emptyList())
    rootDirectory.set(rootProject.layout.projectDirectory)
    fixtureInputs.from(project.extra["driftInputs"])
    marker.set(layout.buildDirectory.file("checks/drift-fixture.ok"))
    // the build of the fixture finds the classes of `main` up to date; it must not build them in parallel with this build
    dependsOn(tasks.named("classes"))
}

val driftWarningTest = tasks.register<DriftFixtureTest>("driftWarningTest") {
    description = "Asserts that the drift fixture without its drifted class compiles, and prints the reactive property warning."
    group = "verification"
    compileTask.set("${project.path}:$driftCompileTask")
    failingTask.set("${project.path}:$driftFailingTask")
    expectedLine.set("")
    expectFailure.set(false)
    warningLines.set(listOf("[unsupported-return-type] ReactiveHolder.name:"))
    forwardedProperties.set(gradle.startParameter.projectProperties.map { (name, value) -> "-P$name=$value" } + "-PdriftWarningsOnly=true")
    fixtureArguments.set(emptyList())
    rootDirectory.set(rootProject.layout.projectDirectory)
    fixtureInputs.from(project.extra["driftInputs"])
    marker.set(layout.buildDirectory.file("checks/drift-warning.ok"))
    dependsOn(tasks.named("classes"))
}
tasks.named("check") { dependsOn(driftFixtureTest, driftWarningTest) }

val unresolvedDirsCompileTask = project.extra.properties["unresolvedDirsCompileTask"] as String?
if (unresolvedDirsCompileTask != null) {
    for ((name, directory, line) in listOf(
        Triple("unresolvedSchemaDirTest", "schema", "[processor-schema-not-found]"),
        Triple("unresolvedClientDirTest", "client", "[client-schema-missing]"))) {
        val unresolvedTest = tasks.register<DriftFixtureTest>(name) {
            description = "Asserts that a relative $directory directory that does not resolve fails the compilation with $line."
            group = "verification"
            compileTask.set("${project.path}:$unresolvedDirsCompileTask")
            failingTask.set("${project.path}:${project.extra.properties["unresolvedDirsFailingTask"] ?: unresolvedDirsCompileTask}")
            expectedLine.set(line)
            expectFailure.set(true)
            warningLines.set(emptyList<String>())
            forwardedProperties.set(gradle.startParameter.projectProperties.map { (key, value) -> "-P$key=$value" })
            fixtureArguments.set(listOf("-PgraphqlUnresolvedDir=$directory"))
            rootDirectory.set(rootProject.layout.projectDirectory)
            fixtureInputs.from(project.extra["unresolvedDirsInputs"])
            marker.set(layout.buildDirectory.file("checks/$name.ok"))
            dependsOn(tasks.named("classes"))
            // one nested build at a time: both builds share the build directory of the fixture
            if (name == "unresolvedClientDirTest") mustRunAfter("unresolvedSchemaDirTest")
        }
        tasks.named("check") { dependsOn(unresolvedTest) }
    }
}

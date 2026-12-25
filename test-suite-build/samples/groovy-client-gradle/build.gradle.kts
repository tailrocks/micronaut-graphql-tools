plugins {
    groovy
    id("io.micronaut.library")
}

val graphqlToolsVersion = providers.gradleProperty("graphqlToolsVersion").get()

java {
    sourceCompatibility = JavaVersion.toVersion("25")
    targetCompatibility = JavaVersion.toVersion("25")
}

micronaut {
    version.set(providers.gradleProperty("micronautPlatformVersion"))
}

// The Micronaut BOM manages a Groovy that cannot read the class files of the newest JDKs; this is not part of the wiring.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.apache.groovy") {
            useVersion(providers.gradleProperty("groovyVersion").get())
        }
    }
}

// tag::dependencies[]
dependencies {
    val graphqlToolsBom = platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:$graphqlToolsVersion")
    implementation(graphqlToolsBom)
    compileOnly(graphqlToolsBom)
    implementation("io.micronaut.graphql.tools:micronaut-graphql-tools")
    // The Groovy compiler loads the visitors from its compile classpath.
    compileOnly("io.micronaut.graphql.tools:micronaut-graphql-tools-processor")
    // tag::client-dependency[]
    implementation("io.micronaut.graphql.tools:micronaut-graphql-tools-client")
    // end::client-dependency[]
}
// end::dependencies[]

dependencies {
    implementation("org.apache.groovy:groovy")
}

// tag::schema-dirs[]
// The directories the compile-time checks read the schema from. Add a directory for schema that the application adds
// by code, so that the checks see it too.
val graphqlSchemaDirs = files("src/main/resources/graphql")

tasks.named<GroovyCompile>("compileGroovy") {
    // The Groovy compiler reads its options from system properties, so it must run in its own JVM (the default).
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.schema.dirs=" +
        graphqlSchemaDirs.files.joinToString(File.pathSeparator) { it.absolutePath })
    // Gradle does not track the schema files by itself: declare them as an input, so that a schema edit reruns the task.
    inputs.files(graphqlSchemaDirs).withPropertyName("graphqlSchemaDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}
// end::schema-dirs[]

// tag::checks[]
// ./gradlew build -PgraphqlChecks=false compiles without the checks: the build prints one note, and the application still
// runs every check of the resolvers at startup.
tasks.named<GroovyCompile>("compileGroovy") {
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.checks=${providers.gradleProperty("graphqlChecks").getOrElse("true")}")
}
// end::checks[]

// tag::client-dirs[]
// The directories of the client schemas: each subdirectory is one schema, with its *.graphqls files and its *.graphql operations.
val graphqlClientDirs = files("src/main/graphql/client")

tasks.named<GroovyCompile>("compileGroovy") {
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.client.dirs=" +
        graphqlClientDirs.files.joinToString(File.pathSeparator) { it.absolutePath })
    // Gradle does not track the client documents by itself: declare them as an input, so that an edited operation reruns the task.
    inputs.files(graphqlClientDirs).withPropertyName("graphqlClientDirs").withPathSensitivity(PathSensitivity.RELATIVE)
}
// end::client-dirs[]

// tag::client-checks[]
// ./gradlew build -PgraphqlClientChecks=false parses and assembles the client operations without validating them: the build prints
// one note.
tasks.named<GroovyCompile>("compileGroovy") {
    options.forkOptions.jvmArgs!!.add("-Dmicronaut.graphql.tools.processor.client.checks=${providers.gradleProperty("graphqlClientChecks").getOrElse("true")}")
}
// end::client-checks[]

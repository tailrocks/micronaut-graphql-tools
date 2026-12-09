// tag::imports[]
import io.micronaut.graphql.tools.gradle.GenerateGraphQLTask
import io.micronaut.graphql.tools.gradle.options.Mode
// end::imports[]

// tag::assignment[]
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = "example.catalog"                                          // a string: = replaces
        typeMappingsFromDependencies = false                                     // a boolean: = replaces
        includes = listOf("**/*.graphqls", "**/*.graphql")                       // a list: = replaces
        excludes = listOf("**/draft/**")
        typeMappings = mapOf("Book.price" to "java.math.BigDecimal")             // a map: = replaces
        schemaDirs = files("src/main/graphql/catalog")                           // a file collection: = replaces
    }
}
// end::assignment[]

// tag::append[]
graphqlTools {
    codegen("appends") {
        mode = Mode.CLIENT
        packageName = "example.appends"
        publishTypeMappings = false
        schemaDirs.from("src/main/graphql/catalog")                              // a file collection: from appends
        includes.add("**/*.graphqls")                                            // a list: add appends one element
        includes.addAll("**/*.graphql", "**/*.md")                              // addAll appends several
        excludes.addAll(listOf("**/draft/**"))                                   // addAll takes a list or an array
        typeMappings.put("Book.price", "java.math.BigDecimal")                   // a map: put appends one entry
        typeMappings.putAll(mapOf("Book.discount" to "java.math.BigDecimal", "Book.tax" to "java.math.BigDecimal"))   // putAll appends several
    }
}
// end::append[]

// tag::register[]
graphqlTools.codegenSpecs.register("registered") {
    mode = Mode.CLIENT
    packageName = "example.registered"
    publishTypeMappings = false
    schemaDirs.from("src/main/graphql/catalog")
    excludes.add("**/draft/**")
}

val appends = graphqlTools.codegenSpecs.named("appends")                         // the spec as a provider, lazily
// end::register[]

// tag::wiring[]
// The generation task of the spec "appends" is generateAppendsGraphQL; its output directory feeds another task.
tasks.register<Copy>("copyAppendsSources") {
    from(tasks.named<GenerateGraphQLTask>("generateAppendsGraphQL").flatMap { it.outputDirectory })
    into(layout.buildDirectory.dir("copied/appends"))
}
// end::wiring[]

// Prints the output directory that the spec reports, for the test to compare with the task's.
tasks.register("printAppendsOutput") {
    val output = appends.flatMap { it.outputDirectory }
    doLast { println("OUTPUT ${output.get().asFile.name}") }
}

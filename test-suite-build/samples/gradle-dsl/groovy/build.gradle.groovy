// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
// end::imports[]

// tag::assignment[]
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = 'example.catalog'                                          // a string: = replaces
        typeMappingsFromDependencies = false                                     // a boolean: = replaces
        includes = ['**/*.graphqls', '**/*.graphql']                             // a list: = replaces
        excludes = ['**/draft/**']
        typeMappings = ['Book.price': 'java.math.BigDecimal']                    // a map: = replaces
        schemaDirs = files('src/main/graphql/catalog')                           // a file collection: = replaces
    }
}
// end::assignment[]

// tag::append[]
graphqlTools {
    codegen('appends') {
        mode = Mode.CLIENT
        packageName = 'example.appends'
        publishTypeMappings = false
        schemaDirs.from('src/main/graphql/catalog')                              // a file collection: from appends
        includes.add('**/*.graphqls')                                            // a list: add appends one element
        includes.addAll('**/*.graphql', '**/*.md')                              // addAll appends several
        excludes.addAll(['**/draft/**'])                                         // addAll takes a list or an array
        typeMappings.put('Book.price', 'java.math.BigDecimal')                   // a map: put appends one entry
        typeMappings.putAll(['Book.discount': 'java.math.BigDecimal'])           // putAll appends several
        typeMappings['Book.tax'] = 'java.math.BigDecimal'                        // an index assignment appends one entry (the Groovy DSL only)
    }
}
// end::append[]

// tag::register[]
graphqlTools.codegenSpecs.register('registered') {
    mode = Mode.CLIENT
    packageName = 'example.registered'
    publishTypeMappings = false
    schemaDirs.from('src/main/graphql/catalog')
    excludes.add('**/draft/**')
}

def appends = graphqlTools.codegenSpecs.named('appends')                         // the spec as a provider, lazily
// end::register[]

// tag::wiring[]
// The generation task of the spec "appends" is generateAppendsGraphQL; its output directory feeds another task.
tasks.register('copyAppendsSources', Copy) {
    from(tasks.named('generateAppendsGraphQL').flatMap { it.outputDirectory })
    into(layout.buildDirectory.dir('copied/appends'))
}
// end::wiring[]

// Prints the output directory that the spec reports, for the test to compare with the task's.
tasks.register('printAppendsOutput') {
    def output = appends.flatMap { it.outputDirectory }
    doLast { println "OUTPUT ${output.get().asFile.name}" }
}

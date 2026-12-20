// tag::imports[]
import io.micronaut.graphql.tools.gradle.DownloadGraphQLSchemaTask
import io.micronaut.graphql.tools.gradle.options.Mode
import java.time.Duration
// end::imports[]

plugins {
    id 'java'
    id 'io.micronaut.graphql.tools'
}

dependencies {
    implementation platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty('micronautPlatformVersion').get()}")
    implementation platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:${providers.gradleProperty('graphqlToolsVersion').get()}")
}

// tag::download[]
// The client is generated from the SDL file that the download task writes into its schema directory.
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = 'example.remote'
        schemaDirs.from('src/main/graphql/remote')
    }
}

tasks.named('downloadGraphQLSchema', DownloadGraphQLSchemaTask) {
    endpoint = providers.gradleProperty('schemaEndpoint').orElse('https://api.example.com/graphql')
    // A secret comes from a provider, so that it is read when the task runs and never stored in the configuration cache.
    headers.put('Authorization', providers.gradleProperty('schemaToken').map { "Bearer $it".toString() })
    connectTimeout = Duration.ofSeconds(5)
    readTimeout = Duration.ofSeconds(20)
}
// end::download[]

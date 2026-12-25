// tag::imports[]
import io.micronaut.graphql.tools.gradle.options.Mode
import io.micronaut.graphql.tools.gradle.options.client.ClientPackageLayout
import io.micronaut.graphql.tools.gradle.options.client.ClientStyle
import io.micronaut.graphql.tools.gradle.options.client.DuplicateOperations
// end::imports[]

plugins {
    id 'java'
    id 'io.micronaut.graphql.tools'
}

def graphqlToolsVersion = providers.gradleProperty('graphqlToolsVersion').get()

java {
    sourceCompatibility = JavaVersion.toVersion('21')
    targetCompatibility = JavaVersion.toVersion('21')
}

dependencies {
    def micronautPlatform = platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty('micronautPlatformVersion').get()}")
    def graphqlToolsBom = platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:$graphqlToolsVersion")
    implementation micronautPlatform
    implementation graphqlToolsBom
    annotationProcessor micronautPlatform
    annotationProcessor graphqlToolsBom
    implementation 'io.micronaut.graphql.tools:micronaut-graphql-tools'
    annotationProcessor 'io.micronaut.graphql.tools:micronaut-graphql-tools-processor'
    annotationProcessor 'io.micronaut:micronaut-inject-java'
    // tag::client-dependencies[]
    annotationProcessor 'io.micronaut.serde:micronaut-serde-processor'
    implementation 'io.micronaut.serde:micronaut-serde-jackson'
    // end::client-dependencies[]
}

// tag::client-spec[]
graphqlTools {
    codegen {
        mode = Mode.CLIENT
        packageName = 'example.catalog'
        schemaDirs.from('src/main/graphql/catalog')
    }
}
// end::client-spec[]

// tag::client-styles[]
// A second client of the same schema in the legacy style: its own package, its own output directory.
graphqlTools {
    codegen('legacy') {
        mode = Mode.CLIENT
        client {
            style = ClientStyle.APOLLO_LEGACY
        }
        packageName = 'example.legacy'
        schemaDirs.from('src/main/graphql/catalog')
        publishTypeMappings = false   // the same schema maps types to different classes in each package
    }
}
// end::client-styles[]

// tag::client-block[]
graphqlTools {
    codegen('blocks') {
        mode = Mode.CLIENT
        packageName = 'example.blocks'
        schemaDirs.from('src/main/graphql/catalog')
        publishTypeMappings = false
        client {
            style = ClientStyle.APOLLO_LEGACY
            packageLayout = ClientPackageLayout.SPLIT
            interfaceName = 'LegacyClient'
            duplicateOperations = DuplicateOperations.DEDUPLICATE
            operations {
                dirs.from('src/main/operations')
                excludes.add('**/draft/**')
            }
        }
    }
}
// end::client-block[]

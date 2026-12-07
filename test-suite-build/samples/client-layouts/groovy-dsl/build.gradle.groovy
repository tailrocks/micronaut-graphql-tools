plugins {
    id 'io.micronaut.graphql.tools' apply false
}

subprojects {
    apply plugin: 'java'
    apply plugin: 'io.micronaut.graphql.tools'

    java {
        sourceCompatibility = JavaVersion.toVersion('21')
        targetCompatibility = JavaVersion.toVersion('21')
    }

    dependencies {
        def micronautPlatform = platform("io.micronaut.platform:micronaut-platform:${providers.gradleProperty('micronautPlatformVersion').get()}")
        def graphqlToolsBom = platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:${providers.gradleProperty('graphqlToolsVersion').get()}")
        implementation micronautPlatform
        implementation graphqlToolsBom
        annotationProcessor micronautPlatform
        annotationProcessor graphqlToolsBom
        annotationProcessor 'io.micronaut:micronaut-inject-java'
        annotationProcessor 'io.micronaut.serde:micronaut-serde-processor'
        implementation 'io.micronaut.serde:micronaut-serde-jackson'
    }
}

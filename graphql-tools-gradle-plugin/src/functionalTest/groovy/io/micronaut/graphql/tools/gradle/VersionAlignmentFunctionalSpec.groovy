/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.gradle

import spock.lang.Unroll

class VersionAlignmentFunctionalSpec extends PluginFunctionalSpec {

    @Unroll
    def "a processor of the library at a version no repository holds fails generateGraphQL with the unresolved message on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild() + '''
            dependencies {
                annotationProcessor("io.micronaut.graphql.tools:micronaut-graphql-tools-processor:9.9.9")
            }
        ''')

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('The GraphQL tools artifacts of this build could not be resolved:')
        result.output.contains('annotationProcessor: micronaut-graphql-tools-processor 9.9.9')
        result.output.contains('gradle dependencyInsight --configuration annotationProcessor --dependency micronaut-graphql-tools-processor')

        where:
        gradle << GRADLE_VERSIONS
    }
}

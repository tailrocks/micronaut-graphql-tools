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

import org.gradle.api.GradleException
import spock.lang.Specification

class VersionAlignmentSpec extends Specification {

    def "resolved artifacts of the plugin version pass"() {
        when:
        VersionAlignment.verify('1.0.0-M6', [
                'annotationProcessor:micronaut-graphql-tools-processor:1.0.0-M6',
                'compileClasspath:micronaut-graphql-tools:1.0.0-M6',
        ])

        then:
        noExceptionThrown()
    }

    def "one stale artifact names its configuration, the artifact and the command"() {
        when:
        VersionAlignment.verify('1.0.0-M6', [
                'compileClasspath:micronaut-graphql-tools-client:1.0.1',
                'compileClasspath:micronaut-graphql-tools:1.0.0-M6',
        ])

        then:
        def e = thrown(GradleException)
        e.message == 'The GraphQL tools artifacts of this build do not have one version. The plugin io.micronaut.graphql.tools is 1.0.0-M6, but\n' +
                '  compileClasspath: micronaut-graphql-tools-client 1.0.1\n' +
                'resolves to another version. Import io.micronaut.graphql.tools:micronaut-graphql-tools-bom:1.0.0-M6 and drop the explicit versions, ' +
                'or use the plugin of the version of that artifact. Find the declaration with: ' +
                'gradle dependencyInsight --configuration compileClasspath --dependency micronaut-graphql-tools-client'
    }

    def "several stale artifacts in two configurations are all named, in the plural"() {
        when:
        VersionAlignment.verify('1.0.0-M6', [
                'annotationProcessor:micronaut-graphql-tools-processor:1.0.1',
                'compileClasspath:micronaut-graphql-tools-client:1.0.1',
                'compileClasspath:micronaut-graphql-tools-codegen:1.0.0-M5',
        ])

        then:
        def e = thrown(GradleException)
        e.message.contains('is 1.0.0-M6, but\n' +
                '  annotationProcessor: micronaut-graphql-tools-processor 1.0.1\n' +
                '  compileClasspath: micronaut-graphql-tools-client 1.0.1\n' +
                '  compileClasspath: micronaut-graphql-tools-codegen 1.0.0-M5\n' +
                'resolve to other versions. ')
        e.message.contains('or use the plugin of the version of those artifacts. Find the declarations with: ' +
                'gradle dependencyInsight --configuration annotationProcessor --dependency micronaut-graphql-tools-processor; ' +
                'gradle dependencyInsight --configuration compileClasspath --dependency micronaut-graphql-tools-client; ' +
                'gradle dependencyInsight --configuration compileClasspath --dependency micronaut-graphql-tools-codegen')
    }

    def "an unresolved artifact names its configuration, the artifact, the requested version and that it could not be resolved"() {
        when:
        VersionAlignment.verify('1.0.0-M6', [
                'annotationProcessor:micronaut-graphql-tools-processor:9.9.9:unresolved',
                'compileClasspath:micronaut-graphql-tools:1.0.0-M6',
        ])

        then:
        def e = thrown(GradleException)
        e.message == 'The GraphQL tools artifacts of this build could not be resolved:\n' +
                '  annotationProcessor: micronaut-graphql-tools-processor 9.9.9\n' +
                'No repository of the build holds the requested version. Find the declaration with: ' +
                'gradle dependencyInsight --configuration annotationProcessor --dependency micronaut-graphql-tools-processor'
    }
}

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


/**
 * The plugin does not read anything that depends on the Java toolchain while the project is configured, so a build that assigns
 * the toolchain after the plugin was applied still configures.
 */
class ToolchainOrderFunctionalSpec extends PluginFunctionalSpec {

    private static final String HEADER = '''
        plugins {
            java
            id("io.micronaut.graphql.tools")
        }
    '''

    def "a toolchain set in afterEvaluate configures, on Gradle #gradle with the configuration cache #cache"() {
        given:
        settings()
        write('build.gradle.kts', HEADER + '''
            afterEvaluate {
                java.toolchain.languageVersion.set(JavaLanguageVersion.of(23))
            }
        ''')

        when:
        def result = build(gradle, 'help', cache)

        then:
        result.task(':help').outcome.name() == 'SUCCESS'

        where:
        [gradle, cache] << [GRADLE_VERSIONS, ['--configuration-cache', '--no-configuration-cache']].combinations()
    }

    def "a toolchain set in the java block and in an applied script configures, on Gradle #gradle with the configuration cache #cache"() {
        given:
        settings()
        write('toolchain-convention.gradle.kts', '''
            afterEvaluate {
                the<JavaPluginExtension>().toolchain.languageVersion.set(JavaLanguageVersion.of(22))
            }
        ''')
        write('build.gradle.kts', HEADER + '''
            apply(from = "toolchain-convention.gradle.kts")
            java {
                toolchain.languageVersion.set(JavaLanguageVersion.of(23))
            }
        ''')

        when:
        def result = build(gradle, 'help', cache)

        then:
        result.task(':help').outcome.name() == 'SUCCESS'

        where:
        [gradle, cache] << [GRADLE_VERSIONS, ['--configuration-cache', '--no-configuration-cache']].combinations()
    }
}

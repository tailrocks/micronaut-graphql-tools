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

import org.gradle.testkit.runner.TaskOutcome
import spock.lang.Unroll

/** Checks that warningsAsErrors fails the generation on a warning, and that flipping it reruns the task. */
class WarningsAsErrorsFunctionalSpec extends PluginFunctionalSpec {

    private static final String PROBE = 'directive @admin on INPUT_FIELD_DEFINITION\n\n' +
            'input ProbeInput {\n  secret: String @admin\n}\n\ntype Query {\n  probe(filter: ProbeInput): String\n}\n'

    private String buildScript(boolean flag) {
        kotlinBuild("""
            codegen {
                packageName = "example"
                directiveAnnotations.put("admin", "io.micronaut.security.annotation.Secured(\\"ADMIN\\")")
                warningsAsErrors = $flag
            }
        """.stripIndent())
    }

    @Unroll
    def "a warning passes by default, fails with warningsAsErrors, and the flip reruns the task on Gradle #gradle"() {
        given:
        settings()
        schema(PROBE)
        write('build.gradle.kts', buildScript(false))

        expect: 'the warning passes without the flag'
        build(gradle, 'generateGraphQL').task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        when: 'the flag is turned on'
        write('build.gradle.kts', buildScript(true))
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then: 'the task is not up to date and fails with the warning as an error'
        failed.task(':generateGraphQL').outcome == TaskOutcome.FAILED
        failed.output.contains('unenforced-input-guard')

        when: 'the flag is turned off again'
        write('build.gradle.kts', buildScript(false))

        then:
        build(gradle, 'generateGraphQL').task(':generateGraphQL').outcome in [TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE, TaskOutcome.FROM_CACHE]

        where:
        gradle << GRADLE_VERSIONS
    }
}

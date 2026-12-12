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

import java.nio.file.Files

class ReferenceCheckFunctionalSpec extends PluginFunctionalSpec {

    @Unroll
    def "a reference directory is checked, a changed file fails with its diff, and a refresh rewrites it on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; referenceDirectory = "reviewed"; refresh = true }'))

        when:
        def refreshed = build(gradle, 'generateGraphQL')

        then:
        refreshed.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        exists('reviewed')

        when:
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; referenceDirectory = "reviewed" }'))
        def checked = build(gradle, 'generateGraphQL')

        then:
        checked.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        when:
        def reviewed = Files.walk(project.resolve('reviewed')).withCloseable { paths ->
            paths.filter { it.toString().endsWith('.java') }.findFirst().get()
        }
        Files.writeString(reviewed, Files.readString(reviewed) + '// a reviewed edit\n')
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.task(':generateGraphQL').outcome == TaskOutcome.FAILED
        failed.output.contains('differ from the reference directory')
        failed.output.contains('-// a reviewed edit')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a refresh is not restored from the build cache, so it writes the reference directory again on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; referenceDirectory = "reviewed"; refresh = true }'))

        when:
        def first = build(gradle, 'generateGraphQL')

        then:
        first.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        exists('reviewed')

        when:
        project.resolve('reviewed').toFile().deleteDir()
        def second = build(gradle, 'clean', 'generateGraphQL')

        then:
        second.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        exists('reviewed')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a refresh is never up to date, so a reference directory deleted alone is written again on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; referenceDirectory = "reviewed"; refresh = true }'))

        when:
        def first = build(gradle, 'generateGraphQL')

        then:
        first.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        exists('reviewed')

        when:
        project.resolve('reviewed').toFile().deleteDir()
        def second = build(gradle, 'generateGraphQL')

        then:
        second.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        exists('reviewed')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a reference directory that is a symbolic link fails the task and nothing outside it is written on Gradle #gradle"() {
        given:
        settings()
        schema()
        def outside = Files.createDirectories(project.resolve('outside'))
        Files.writeString(outside.resolve('victim.txt'), 'keep\n')
        Files.createSymbolicLink(project.resolve('reviewed'), outside.toAbsolutePath())
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; referenceDirectory = "reviewed"; refresh = true }'))

        when:
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.task(':generateGraphQL').outcome == TaskOutcome.FAILED
        failed.output.contains('is a symbolic link')
        Files.readString(outside.resolve('victim.txt')) == 'keep\n'
        Files.list(outside).withCloseable { it.count() } == 1

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a reference directory below a symbolic link parent fails the task and nothing outside it is written on Gradle #gradle"() {
        given:
        settings()
        schema()
        def outside = Files.createDirectories(project.resolve('outside'))
        Files.writeString(outside.resolve('victim.txt'), 'keep\n')
        Files.createSymbolicLink(project.resolve('refs'), outside.toAbsolutePath())
        write('build.gradle.kts', kotlinBuild("codegen { packageName = \"example\"; referenceDirectory = \"refs/reviewed\"; refresh = ${refresh} }"))

        when:
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.task(':generateGraphQL').outcome == TaskOutcome.FAILED
        failed.output.contains('below the symbolic link')
        Files.list(outside).withCloseable { it.map { it.fileName.toString() }.toList() } == ['victim.txt']

        where:
        [gradle, refresh] << [GRADLE_VERSIONS, [true, false]].combinations()
    }

    @Unroll
    def "a reference directory outside the project fails the task on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; referenceDirectory = "../elsewhere"; refresh = true }'))

        when:
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.task(':generateGraphQL').outcome == TaskOutcome.FAILED
        failed.output.contains('is not inside the project directory')
        !Files.exists(project.resolveSibling('elsewhere'))

        where:
        gradle << GRADLE_VERSIONS
    }
}

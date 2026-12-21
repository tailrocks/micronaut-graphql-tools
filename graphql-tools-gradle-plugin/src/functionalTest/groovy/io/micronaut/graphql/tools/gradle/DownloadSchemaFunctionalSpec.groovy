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

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import spock.lang.AutoCleanup

import java.nio.file.Files

/**
 * The download task against a local server: it writes the SDL that the generation reads, it is never run by another task, it keeps
 * a secret header out of the configuration cache and of every message, and a failure leaves the previous file.
 */
class DownloadSchemaFunctionalSpec extends PluginFunctionalSpec {

    private static final String TOKEN_VARIABLE = 'SCHEMA_TOKEN'

    @AutoCleanup FakeSchemaServer server = new FakeSchemaServer()

    private String download(String body = '', String headers = '', String extension = 'codegen { packageName = "example" }',
                            String path = '/graphql') {
        "import java.time.Duration\n" + kotlinBuild(extension) + """
            tasks.named<io.micronaut.graphql.tools.gradle.DownloadGraphQLSchemaTask>("downloadGraphQLSchema") {
                endpoint = "${server.url(path)}"
                $headers
                $body
            }
        """.stripIndent()
    }

    private static final String TOKEN_HEADER =
            "headers.put(\"Authorization\", providers.environmentVariable(\"$TOKEN_VARIABLE\").map { \"Bearer \$it\" })"

    private GradleRunner withToken(GradleRunner runner, String token) {
        runner.withEnvironment(System.getenv() + [(TOKEN_VARIABLE): token])
    }

    def "the task writes the SDL next to the schema files, and the generation reads it on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download())

        when:
        def result = build(gradle, 'downloadGraphQLSchema')

        then:
        outcome(result, ':downloadGraphQLSchema') == TaskOutcome.SUCCESS
        exists('src/main/resources/graphql/remote-schema.graphqls')
        project.resolve('src/main/resources/graphql/remote-schema.graphqls').text.contains('type Book {\n  author: Author!\n  id: ID!\n  title: String!\n}')
        result.output.contains('Downloaded the GraphQL schema to')

        when:
        def generated = build(gradle, 'generateGraphQL')

        then:
        outcome(generated, ':generateGraphQL') == TaskOutcome.SUCCESS
        exists('build/generated/sources/graphqlTools/main/example/model/Book.java')
        outcome(generated, ':downloadGraphQLSchema') == null

        where:
        gradle << GRADLE_VERSIONS
    }

    def "no other task runs the download, so a build reads the network only when asked on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', download())

        when:
        def result = build(gradle, 'generateGraphQL', 'processResources')

        then:
        outcome(result, ':downloadGraphQLSchema') == null
        server.requests.empty
        !exists('src/main/resources/graphql/remote-schema.graphqls')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "download and generation in one invocation run in that order, with every task that reads the schema directory on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download())

        when:
        def result = build(gradle, 'generateGraphQL', 'processResources', 'downloadGraphQLSchema')

        then:
        outcome(result, ':downloadGraphQLSchema') == TaskOutcome.SUCCESS
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        ranBefore(result, ':downloadGraphQLSchema', ':generateGraphQL')
        exists('build/generated/sources/graphqlTools/main/example/model/Author.java')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a second run is never up to date, asks the server again, and leaves an unchanged file alone on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download())
        build(gradle, 'downloadGraphQLSchema')
        def file = project.resolve('src/main/resources/graphql/remote-schema.graphqls')
        def before = Files.readAllBytes(file)

        when:
        def again = build(gradle, 'downloadGraphQLSchema')

        then:
        outcome(again, ':downloadGraphQLSchema') == TaskOutcome.SUCCESS
        server.requests.size() == 2
        Files.readAllBytes(file) == before
        again.output.contains('is unchanged')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a header from the environment is sent, is read again when the cache entry is reused, and is not in the entry on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download('', TOKEN_HEADER))

        when:
        def first = withToken(runner(gradle, 'downloadGraphQLSchema', CONFIGURATION_CACHE), 'token-one-7f3a').build()

        then:
        outcome(first, ':downloadGraphQLSchema') == TaskOutcome.SUCCESS
        first.output.contains('Configuration cache entry stored')
        !cacheProblems(first)
        server.requests.last().authorization == 'Bearer token-one-7f3a'

        when:
        def second = withToken(runner(gradle, 'downloadGraphQLSchema', CONFIGURATION_CACHE), 'token-two-9c1d').build()

        then:
        second.output.contains('Reusing configuration cache')
        outcome(second, ':downloadGraphQLSchema') == TaskOutcome.SUCCESS
        server.requests.last().authorization == 'Bearer token-two-9c1d'
        !cacheProblems(second)

        and: 'the value of the first run was not kept in the entry, or the second run would have sent it again'
        !first.output.contains('token-one-7f3a')
        !second.output.contains('token-two-9c1d')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a literal header works, and no output of the build shows its value on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download('', 'headers.put("X-Api-Key", "literal-key-5e2b")'))

        when:
        def result = runner(gradle, 'downloadGraphQLSchema', '--info').build()

        then:
        server.requests.last()['x-api-key'] == 'literal-key-5e2b'
        !result.output.contains('literal-key-5e2b')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a failed download fails the build with the reason, keeps the previous file and shows no header value on Gradle #gradle"() {
        given:
        settings()
        schema('type Query { kept: String }\n', 'src/main/resources/graphql/remote-schema.graphqls')
        write('build.gradle.kts', download('', 'headers.put("Authorization", "Bearer failing-token-3d8e")'))
        server.canned(500, 'upstream exploded')

        when:
        def result = buildAndFail(gradle, 'downloadGraphQLSchema')

        then:
        outcome(result, ':downloadGraphQLSchema') == TaskOutcome.FAILED
        result.output.contains("answered with HTTP status 500 (content type application/json; the response body is omitted because the request carried credentials)")
        !result.output.contains('upstream exploded')
        !result.output.contains('failing-token-3d8e')
        project.resolve('src/main/resources/graphql/remote-schema.graphqls').text == 'type Query { kept: String }\n'

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a failed download of an endpoint with a credential in its path shows the origin and no path on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download('', '', 'codegen { packageName = "example" }', '/v1/cap-t0k3n-9f8e7d/graphql'))
        server.canned(500, 'upstream exploded')

        when:
        def result = buildAndFail(gradle, 'downloadGraphQLSchema')

        then:
        outcome(result, ':downloadGraphQLSchema') == TaskOutcome.FAILED
        result.output.contains("The GraphQL endpoint ${server.shown()} answered with HTTP status 500 (content type application/json; the response body is omitted because the request carried credentials)")
        !result.output.contains('upstream exploded')
        !result.output.contains('cap-t0k3n')
        !result.output.contains('/v1/')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a server with introspection turned off fails with that reason on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download())
        server.graphql(FakeSchemaServer.SDL, false)

        when:
        def result = buildAndFail(gradle, 'downloadGraphQLSchema')

        then:
        result.output.contains('the server seems to have introspection disabled')
        !exists('src/main/resources/graphql/remote-schema.graphqls')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a task without an endpoint fails with the name of the property on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', kotlinBuild())

        when:
        def result = buildAndFail(gradle, 'downloadGraphQLSchema')

        then:
        result.output.contains("property 'endpoint' doesn't have a configured value")

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a timeout and a file of the build are used, and a slow server fails at the read timeout on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download('''
            outputFile = layout.projectDirectory.file("remote/other.graphqls")
            connectTimeout = Duration.ofMillis(300)
            readTimeout = Duration.ofMillis(300)
        '''.stripIndent()))
        server.slow(3000)

        when:
        def result = buildAndFail(gradle, 'downloadGraphQLSchema')

        then:
        result.output.contains('did not answer in time (connect timeout PT0.3S, read timeout PT0.3S)')
        !exists('remote/other.graphqls')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a limit of the response of the build is used, and a response over it fails the task with the limit on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download('maxResponseBytes = 1000L'))
        server.canned(200, '{"data":"BODYMARKER' + 'x' * 2000 + '"}')

        when:
        def result = buildAndFail(gradle, 'downloadGraphQLSchema')

        then:
        result.output.contains("sent more than 1000 bytes (maxResponseBytes), so the download stops. Raise maxResponseBytes only if the schema is that large.")
        !result.output.contains('BODYMARKER')
        !exists('src/main/resources/graphql/remote-schema.graphqls')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a limit of the response that is zero or negative fails with a message of its own on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download("maxResponseBytes = ${limit}L"))

        when:
        def result = buildAndFail(gradle, 'downloadGraphQLSchema')

        then:
        result.output.contains("The maxResponseBytes must be positive, but it is ${limit}.")
        server.requests.empty

        where:
        [gradle, limit] << [GRADLE_VERSIONS, [0, -1]].combinations()
    }

    def "another task of the type downloads another endpoint into its own file on Gradle #gradle"() {
        given:
        settings()
        def other = new FakeSchemaServer('type Query { other: String }')
        write('build.gradle.kts', kotlinBuild() + """
            tasks.register<io.micronaut.graphql.tools.gradle.DownloadGraphQLSchemaTask>("downloadOther") {
                endpoint = "${other.url()}"
                outputFile = layout.projectDirectory.file("other/other.graphqls")
            }
        """.stripIndent())

        when:
        def result = build(gradle, 'downloadOther')

        then:
        outcome(result, ':downloadOther') == TaskOutcome.SUCCESS
        project.resolve('other/other.graphqls').text.contains('other: String')
        !exists('src/main/resources/graphql/remote-schema.graphqls')

        cleanup:
        other.close()

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the default file follows the schema directory of the spec main on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download('', '', 'codegen { packageName = "example"; schemaDirs.from("src/main/graphql/spec") }'))

        when:
        build(gradle, 'downloadGraphQLSchema')

        then:
        exists('src/main/graphql/spec/remote-schema.graphqls')
        !exists('src/main/resources/graphql/remote-schema.graphqls')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the default file is in the first schema directory in declaration order, not the first by name on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download() + '\ngraphqlTools { schemaDirs.from("src/main/graphql/zeta", "src/main/graphql/alpha") }\n')

        when:
        build(gradle, 'downloadGraphQLSchema')

        then:
        exists('src/main/graphql/zeta/remote-schema.graphqls')
        !exists('src/main/graphql/alpha/remote-schema.graphqls')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the default file follows graphqlTools.schemaDirs on Gradle #gradle"() {
        given:
        settings()
        write('build.gradle.kts', download() + '\ngraphqlTools { schemaDirs.from("src/main/graphql/remote") }\n')

        when:
        build(gradle, 'downloadGraphQLSchema')

        then:
        exists('src/main/graphql/remote/remote-schema.graphqls')
        !exists('src/main/resources/graphql/remote-schema.graphqls')

        where:
        gradle << GRADLE_VERSIONS
    }
}

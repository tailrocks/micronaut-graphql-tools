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
package io.micronaut.graphql.tools.client.testing

import spock.lang.Shared
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/** The guide page of client testing names the module and every public type of the kit. */
class DocsPageSpec extends Specification {

    @Shared Path root = Paths.get(System.getProperty('docs.root'))
    @Shared String page = Files.readString(root.resolve('src/main/docs/guide/client/clientTesting.adoc'))
    @Shared String readme = Files.readString(root.resolve('graphql-tools-client-testing/README.md'))
    @Shared String serverSource = javadocText(root.resolve(MAIN + 'GraphQLStubServer.java'))
    @Shared String extensionSource = javadocText(root.resolve(MAIN + 'junit/GraphQLStubExtension.java'))
    @Shared String matcherSource = javadocText(root.resolve(MAIN + 'RequestMatcher.java'))
    @Shared String replySource = javadocText(root.resolve(MAIN + 'Reply.java'))
    @Shared String fixturesSource = javadocText(root.resolve(MAIN + 'GraphQLFixtures.java'))
    @Shared String assertionsSource = javadocText(root.resolve(MAIN + 'WireAssertions.java'))

    private static final String MAIN = 'graphql-tools-client-testing/src/main/java/io/micronaut/graphql/tools/client/testing/'

    /** The source with each line break of a comment turned into one space, so that a phrase that wraps is still found. */
    private static String javadocText(Path source) {
        Files.readString(source).replaceAll(/\s*\n\s*(\*\s*)?/, ' ')
    }

    /** A whole word: {@code Reply} is not found in {@code ReplyFunction} or {@code thenReply}. */
    static boolean containsWord(String text, String word) {
        text =~ /(?<![A-Za-z0-9_])${java.util.regex.Pattern.quote(word)}(?![A-Za-z0-9_])/
    }

    void "the page names #name"() {
        expect:
        containsWord(page, name)

        where:
        name << ['micronaut-graphql-tools-client-testing', 'GraphQLStubServer', 'GraphQLStubExtension', 'Reply', 'ReplyFunction',
                 'RequestMatcher', 'RecordedRequest', 'awaitRequests', 'getOnlyRequest', 'thenReplyInOrder', 'thenAnswer', 'reset()',
                 'jdk.httpserver', 'AutoCleanup', 'Reply.disconnect', 'GraphQLFixtures', 'WireAssertions', 'Reply.json', 'replyWith', 'bodyJson',
                 'assertBody', 'assertVariables', 'assertExtensions', 'assertOperationName', 'dataReply', 'responseReply', 'decodeData',
                 'decodeResponse']
    }

    void "a name counts only as a whole word"() {
        expect:
        !containsWord('the ReplyFunction and thenReply', 'Reply')
        containsWord('a `Reply` has', 'Reply')
        containsWord('see Reply.disconnect', 'Reply')
        containsWord('call reset() twice', 'reset()')
        !containsWord('call preset() twice', 'reset()')
        !containsWord('call my_reset() twice', 'reset()')
    }

    void "the page includes the stub examples of the three suites by their tags"() {
        expect:
        ['stub-start', 'stub-operation', 'stub-sequence', 'stub-failure', 'stub-recorded', 'stub-junit'].every { page.contains("example.client.StubServerClientTest") && page.contains(it) }
    }

    void "the page includes the fixture and wire assertion examples of the three suites by their tags"() {
        expect:
        ['fixture-decode', 'fixture-reply', 'wire-assertion'].every { page.contains("example.client.ClientFixturesTest") && page.contains(it) }
    }

    void "the public API page lists the module and its types"() {
        given:
        def api = Files.readString(root.resolve('src/main/docs/guide/publicApi.adoc'))

        expect:
        api.contains('=== micronaut-graphql-tools-client-testing')
        ['GraphQLStubServer', 'Reply', 'ReplyFunction', 'RequestMatcher', 'RecordedRequest', 'GraphQLFixtures', 'WireAssertions'].every { api.contains("`${it}`") }
        api.contains('`io.micronaut.graphql.tools.client.testing.junit`')
        api.contains('`GraphQLStubExtension`')
    }

    void "a request that the JDK parser rejects is documented as answered by the JDK and not recorded, not as recorded"() {
        expect:
        !page.contains('Every request is recorded')
        !readme.contains('records every request')
        !serverSource.contains('records every request')
        [page, readme, serverSource].every { it.contains('//graphql') && it.contains('not recorded') }
    }

    void "the lifecycle docs say one server for a class under the per-class lifecycle and no parallel safety for a shared server"() {
        expect:
        page.contains('per-method lifecycle')
        extensionSource.contains('per-method lifecycle')
        extensionSource.contains('PER_CLASS')
        page.contains('PER_CLASS')
        page.contains('shared server is not safe under parallel execution')
        extensionSource.contains('not safe under parallel execution')
    }

    void "the docs say the shared server is reset after each test, and that a rule of a BeforeAll method does not survive the first test"() {
        expect:
        !page.contains('reset before each test')
        !extensionSource.contains('reset before each test')
        page.contains('reset after each test')
        extensionSource.contains('reset after each test')
        [page, extensionSource].every { it.contains('@BeforeAll') && it.contains('first test') && it.contains('@BeforeEach') }
    }

    void "the docs say that a cut-off reply is dropped and that a reply racing the reset may still reach the old connection"() {
        expect:
        !page.contains('is never sent')
        !serverSource.contains('is never sent')
        [page, serverSource].every { it.contains('may still reach the old connection') }
    }

    void "the docs say that a reply is checked where it is built, a 204 or 304 with a body included"() {
        expect:
        [page, replySource].every { it.contains('204') && it.contains('304') && it.contains('CR or LF') }
        replySource.contains('IllegalArgumentException')
    }

    void "the docs say that a path is US-ASCII and give the escaped form"() {
        expect:
        page.contains('US-ASCII')
        page.contains('%C3%BC')
        serverSource.contains('US-ASCII')
    }

    void "the docs say that the default reply is a rule that a later rule overrides and reset removes"() {
        expect:
        !serverSource.contains('until a rule is added')
        serverSource.contains('removes it')
        page.contains('`reset()` removes it')
    }

    void "the docs name the JUnit Jupiter version of the build and invent no floor"() {
        given:
        def version = org.junit.jupiter.api.Test.package.implementationVersion.split(/\./).take(2).join('.')

        expect:
        !page.contains('5.13')
        !extensionSource.contains('5.13')
        !page.contains('or newer')
        page.contains("JUnit Jupiter ${version}")
        extensionSource.contains("JUnit Jupiter ${version}")
    }

    void "the variables matcher documents which mapper parses its text"() {
        expect:
        matcherSource.contains('default mapper')
        page.contains('default mapper')
    }

    void "the docs say that a reply to a HEAD request drops its body, and that a truncated one is sent complete, without a body"() {
        expect:
        [page, replySource].every { it.contains('HEAD') && it.contains('drops its body') }
        replySource.contains('A truncated reply to a {@code HEAD} request is sent as a complete reply without a body')
    }

    void "the docs say that a header name must be an HTTP token, and what is not checked"() {
        expect:
        page.contains('a header name that is not an HTTP token (RFC 9110: letters, digits and a few symbols such as `-`, `_` and `.`, ' +
                'so no colon, space or non-ASCII character, and not empty)')
        replySource.contains('a header name that is not an HTTP token (RFC 9110: one or more of the letters, digits and ' +
                '{@code !#$%&\'*+-.^_`|~}, so no colon, space, control character or non-ASCII character, and not empty)')
        page.contains('the reply could not be written')
        !replySource.contains('a valid reply cannot fail')
    }

    void "the docs say that the module has an api dependency on the client, and that only the fixtures and the assertions use it"() {
        expect:
        [page, readme].every { it.contains('graphql-tools-client') && it.contains('GraphQLFixtures') && it.contains('WireAssertions') }
        page.contains('`api` dependency on `micronaut-graphql-tools-client`')
        readme.contains('`api` on `micronaut-graphql-tools-client`')
        fixturesSource.contains('OperationDescriptor')
        assertionsSource.contains('OperationDescriptor')
    }

    void "the docs say that a JSON comparison ignores the order of the members, names each path, and that null means an absent member"() {
        expect:
        page.contains('the order of the members of an object does not matter')
        assertionsSource.contains('the order of the members of an object does not matter')
        page.contains('names each differing path')
        assertionsSource.contains('names each differing path')
        page.contains('`null` stands for a member that must be absent')
        assertionsSource.contains('{@code null} stands for a member that must be absent')
        assertionsSource.contains('{@link AssertionError}')
        assertionsSource.contains('{@link IllegalArgumentException}')
    }

    void "the docs say that numbers compare by numeric value, that an integer is exact, and that a fractional number is read as a double"() {
        expect:
        [page, assertionsSource].every {
            it.contains('Numbers are compared by numeric value') &&
                    it.contains('An integer of any size is exact') &&
                    it.contains('A fractional number is parsed as a double by the default mapper, so precision beyond a double is not checked') &&
                    it.contains('A number in a message is written as the parsed node renders it') &&
                    !it.contains('keeps its exact value')
        }
    }

    void "the docs say that the variables matcher compares with the same comparison as the wire assertions"() {
        expect:
        page.contains('the `variables` matcher uses the same comparison as the wire assertions')
        matcherSource.contains('uses the same comparison as the wire assertions')
        !matcherSource.contains('a number keeps its exact value')
        !page.contains('a structural JSON comparison that keeps the exact value of a number')
    }

    void "the docs say what a fixture is: a class path text read as UTF-8 next to an anchor class, and the data or the whole response"() {
        expect:
        [page, fixturesSource].every { it.contains('A fixture is read from the class path as UTF-8, next to an anchor class') }
        page.contains('either the JSON of the `data` member only')
        fixturesSource.contains('either the JSON of the {@code data} member only')
        page.contains('or a whole response with `data`, `errors` and `extensions`')
        fixturesSource.contains('or a whole response with {@code data}, {@code errors} and {@code extensions}')
        page.contains('A name that names no file, a directory, a missing file and a file that is not valid UTF-8 throw ' +
                '`IllegalArgumentException` that names the resource.')
        fixturesSource.contains('A name that names no file, a directory, a missing file and a file that is not valid UTF-8 throw ' +
                '{@link IllegalArgumentException} with the name that was looked up.')
    }

    void "the docs say that a fixture skips one byte order mark, and that wire text with a byte order mark is refused"() {
        expect:
        page.contains('One UTF-8 byte order mark at the start of a fixture is skipped, because editors write one.')
        fixturesSource.contains('One UTF-8 byte order mark at the start of a fixture is skipped, because editors write one.')
        page.contains('The text of a request and the expected text of an assertion are wire text, and a byte order mark at the start of ' +
                'it makes it invalid JSON.')
        assertionsSource.contains('The text of a request and the expected text of an assertion are wire text, and a byte order mark at the ' +
                'start of it makes it invalid JSON.')
    }

    void "the docs say that the decoders read the first value and ignore the text after it, as the client does"() {
        expect:
        page.contains('Like the decoding of a response by the client, `decodeData` and `decodeResponse` read the first JSON value and ' +
                'ignore any text after it.')
        fixturesSource.contains('Like the decoding of a response by the client, {@link #decodeData} and {@link #decodeResponse} read the ' +
                'first JSON value and ignore any text after it.')
    }

    void "the docs say that a member that a body sends twice is read once, with its last value"() {
        expect:
        page.contains('A member that a body sends twice is read once, with its last value, so the assertions cannot see the duplicate.')
        assertionsSource.contains('A member that a body sends twice is read once, with its last value, so the assertions cannot see the ' +
                'duplicate.')
    }

    void "the docs say that a fixture name must name a file, not a directory, and that text after the JSON value fails where the reply is built"() {
        expect:
        page.contains('A name that is empty, that ends with `/` or whose last segment is `.` or `..` names no file, and neither does the ' +
                'name of a directory.')
        fixturesSource.contains('A name that is empty, that ends with {@code /} or whose last segment is {@code .} or {@code ..} names no ' +
                'file, and neither does the name of a directory.')
        page.contains('a fixture with text after the JSON value')
        fixturesSource.contains('a fixture with text after the JSON value')
    }

    void "the wire assertion example of each language builds its JSON with the mapper, and does not paste the document into a string"() {
        expect:
        snippetOf(path).contains('writeValueAsString')
        !(snippetOf(path) =~ /["']\s*\+\s*SearchProfile\.DOCUMENT|\$\{SearchProfile\.DOCUMENT\}/)

        where:
        path << ['test-suite-java/src/serdeTest/java/example/client/ClientFixturesTest.java',
                 'test-suite-kotlin/src/serdeTest/kotlin/example/client/ClientFixturesTest.kt',
                 'test-suite-groovy/src/serdeTest/groovy/example/client/ClientFixturesTest.groovy']
    }

    void "the release note of the fixtures describes additions, and says the recorded request is not released"() {
        given:
        def note = Files.readString(root.resolve('src/main/docs/guide/release-notes/unreleased/1821.adoc'))

        expect:
        !containsWord(note, 'now')
        !containsWord(note, 'gains')
        !containsWord(note, 'refuses')
        note.contains('`RecordedRequest` is part of the stub server that has not been released, so its `bodyJson` component changes no released API')
    }

    /** The lines of the example between its tags, as the guide includes them. */
    private String snippetOf(String path) {
        def text = Files.readString(root.resolve(path))
        def start = text.indexOf('tag::wire-assertion[]')
        def end = text.indexOf('end::wire-assertion[]')
        assert start >= 0 && end > start
        text.substring(start, end)
    }
}

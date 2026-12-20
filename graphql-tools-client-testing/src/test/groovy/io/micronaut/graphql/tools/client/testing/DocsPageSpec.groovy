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
                 'jdk.httpserver', 'AutoCleanup', 'Reply.disconnect']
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

    void "the public API page lists the module and its types"() {
        given:
        def api = Files.readString(root.resolve('src/main/docs/guide/publicApi.adoc'))

        expect:
        api.contains('=== micronaut-graphql-tools-client-testing')
        ['GraphQLStubServer', 'Reply', 'ReplyFunction', 'RequestMatcher', 'RecordedRequest'].every { api.contains("`${it}`") }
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
}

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

import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

import static io.micronaut.graphql.tools.client.testing.GraphQLFixtures.dataReply
import static io.micronaut.graphql.tools.client.testing.GraphQLFixtures.decodeData
import static io.micronaut.graphql.tools.client.testing.GraphQLFixtures.decodeResponse
import static io.micronaut.graphql.tools.client.testing.GraphQLFixtures.resource
import static io.micronaut.graphql.tools.client.testing.GraphQLFixtures.responseReply

/** A fixture is a class path text that is decoded through the descriptor of the operation, or sent by the stub as a reply. */
class GraphQLFixturesSpec extends Specification {

    private static final String DIR = 'fixtures-data/'

    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')
    @AutoCleanup GraphQLHttpClient.Managed client = GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build()

    private static final String MARK = '\ufeff'
    private static final String MARK_MESSAGE = 'a byte order mark is not allowed in JSON text'

    private final TestOperation<Map<String, Object>> getOrder = new TestOperation('GetOrder', [id: '1'])
    private final TestOperation<Integer> getCount = new TestOperation('GetCount', [:], Argument.of(Integer), null)

    @TempDir Path tempDir

    // closed after each feature, so that the loader releases the temp jar
    @AutoCleanup GroovyClassLoader loader = new GroovyClassLoader(GraphQLFixturesSpec.classLoader)

    void "a resource is read as UTF-8 text from the class path, next to the anchor class"() {
        expect:
        resource(GraphQLFixturesSpec, DIR + 'order-data.json').contains('"note": "café 中"')
    }

    void "a name that starts with a slash is absolute"() {
        expect:
        resource(GraphQLFixturesSpec, '/io/micronaut/graphql/tools/client/testing/fixtures-data/order-data.json') ==
                resource(GraphQLFixturesSpec, DIR + 'order-data.json')
    }

    void "a missing resource fails with the name that was looked up"() {
        when:
        resource(GraphQLFixturesSpec, DIR + 'absent.json')

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('io/micronaut/graphql/tools/client/testing/fixtures-data/absent.json')
        failure.message.contains('GraphQLFixturesSpec')
    }

    void "a resource that is not valid UTF-8 fails and does not decode to replacement characters"() {
        when:
        resource(GraphQLFixturesSpec, DIR + 'invalid-utf8.json')

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('UTF-8')
        failure.message.contains('invalid-utf8.json')
    }

    void "data that is stored as a fixture decodes into the result type of the operation"() {
        expect:
        decodeData(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-data.json') == [id: '1', note: 'café 中']
    }

    void "a full response that is stored as a fixture decodes with its errors and extensions"() {
        when:
        def response = decodeResponse(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-response.json')

        then:
        response.data == [id: '1', note: null]
        response.errors.size() == 1
        response.errors[0].message == 'the note is unavailable'
        response.extensions == [cost: 3]
    }

    void "decoding a fixture that does not fit the operation fails as the descriptor does"() {
        given:
        def wrongType = new TestOperation('GetOrder', [:], Argument.of(Integer))

        when:
        decodeData(wrongType, mapper, GraphQLFixturesSpec, DIR + 'order-wrong-shape.json')

        then:
        def failure = thrown(GraphQLClientException)
        failure.code == GraphQLClientException.DECODE_ERROR
    }

    void "the stub answers with a data fixture and the real client decodes what the fixture decodes to"() {
        given:
        server.on(RequestMatcher.operation('GetOrder')).thenReply(dataReply(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-data.json'))

        when:
        def response = client.executeBlocking(getOrder)

        then:
        response.dataOrThrow() == decodeData(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-data.json')
        response.dataOrThrow().note == 'café 中'
    }

    void "the stub answers with a full response fixture, errors and extensions included"() {
        given:
        server.replyWith(responseReply(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-response.json'))

        when:
        def response = client.executeBlocking(getOrder)

        then:
        response.data == [id: '1', note: null]
        response.errors()*.message() == ['the note is unavailable']
        response.extensions() == [cost: 3]
    }

    void "a reply of a fixture is a 200 JSON response that a refinement can change"() {
        when:
        def reply = dataReply(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-data.json')

        then:
        reply.status() == 200
        reply.headers()['Content-Type'] == ['application/json']
        reply.withStatus(503).status() == 503
    }

    void "a fixture that does not fit the operation fails where the reply is built, and names the fixture and the operation"() {
        given:
        def wrongType = new TestOperation('GetOrder', [:], Argument.of(Integer))

        when:
        dataReply(wrongType, mapper, GraphQLFixturesSpec, DIR + 'order-wrong-shape.json')

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('order-wrong-shape.json')
        failure.message.contains('GetOrder')
        failure.cause instanceof GraphQLClientException
    }

    private void invoke(String method, String name) {
        switch (method) {
            case 'resource': resource(GraphQLFixturesSpec, name); break
            case 'decodeData': decodeData(getOrder, mapper, GraphQLFixturesSpec, name); break
            case 'decodeResponse': decodeResponse(getOrder, mapper, GraphQLFixturesSpec, name); break
            case 'dataReply': dataReply(getOrder, mapper, GraphQLFixturesSpec, name); break
            case 'responseReply': responseReply(getOrder, mapper, GraphQLFixturesSpec, name); break
            default: throw new IllegalArgumentException(method)
        }
    }

    void "a fixture that is not JSON fails where the reply is built, and the message says why and names the fixture"() {
        when:
        invoke(method, DIR + file)

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message == "the fixture \"${DIR}${file}\" ${problem}".toString()

        where:
        method          | file                                | problem
        'dataReply'     | 'truncated-data.json'               | 'is not valid JSON: Unexpected end-of-input within/between Object entries'
        'responseReply' | 'truncated.json'                    | 'is not valid JSON: Unexpected end-of-input within/between Object entries'
        'dataReply'     | 'malformed.json'                    | 'is not valid JSON: Unexpected character (\'o\' (code 111)): was expecting double-quote to start property name'
        'responseReply' | 'malformed.json'                    | 'is not valid JSON: Unexpected character (\'o\' (code 111)): was expecting double-quote to start property name'
        'dataReply'     | 'empty.json'                        | 'is empty'
        'responseReply' | 'empty.json'                        | 'is empty'
        'dataReply'     | 'bom-only.json'                     | 'is empty'
        'responseReply' | 'bom-only.json'                     | 'is empty'
        'dataReply'     | 'order-data-twice.json'             | 'has text after the JSON value'
        'responseReply' | 'order-response-trailing.json'      | 'has text after the JSON value'
    }

    void "a fixture that starts with a byte order mark, as an editor writes it, is read without the mark"() {
        expect:
        resource(GraphQLFixturesSpec, DIR + 'bom-object.json') == resource(GraphQLFixturesSpec, DIR + 'order-data.json')
        resource(GraphQLFixturesSpec, DIR + 'bom-scalar.json') == '7\n'
    }

    void "only one byte order mark is skipped, so a second one stays in the text"() {
        expect:
        resource(GraphQLFixturesSpec, DIR + 'bom-twice.json') == MARK + resource(GraphQLFixturesSpec, DIR + 'order-data.json')
    }

    void "a fixture with a byte order mark decodes, as an object, as a scalar and as a whole response"() {
        expect:
        decodeData(getOrder, mapper, GraphQLFixturesSpec, DIR + 'bom-object.json') == [id: '1', note: 'café 中']
        decodeData(getCount, mapper, GraphQLFixturesSpec, DIR + 'bom-scalar.json') == 7
        decodeResponse(getOrder, mapper, GraphQLFixturesSpec, DIR + 'bom-response.json').data == [id: '1', note: null]
    }

    void "a fixture with a byte order mark builds a reply whose body is valid JSON without the mark"() {
        when:
        def body = replyOf(method, file).body()

        then:
        !body.contains(MARK)
        JsonText.parseOrNull(mapper, body.getBytes('UTF-8')) != null
        body == expected

        where:
        method          | file               | expected
        'dataReply'     | 'bom-object.json'  | '{"data":{\n  "order": {"id": "1", "note": "café 中"}\n}\n}'
        'dataReply'     | 'bom-scalar.json'  | '{"data":7\n}'
        'responseReply' | 'bom-response.json' | '{\n  "data": {"order": {"id": "1", "note": null}},\n  "errors": [{"message": "the note is unavailable", "path": ["order", "note"]}],\n  "extensions": {"cost": 3}\n}\n'
    }

    private Reply.Response replyOf(String method, String file) {
        def operation = file == 'bom-scalar.json' ? getCount : getOrder
        method == 'dataReply' ? dataReply(operation, mapper, GraphQLFixturesSpec, DIR + file) :
                responseReply(operation, mapper, GraphQLFixturesSpec, DIR + file)
    }

    void "the stub answers with a fixture that has a byte order mark, and the client decodes it"() {
        given:
        server.on(RequestMatcher.operation('GetCount')).thenReply(dataReply(getCount, mapper, GraphQLFixturesSpec, DIR + 'bom-scalar.json'))

        expect:
        client.executeBlocking(getCount).dataOrThrow() == 7
    }

    void "a second byte order mark is not valid JSON, and the message says so"() {
        when:
        invoke(method, DIR + 'bom-twice.json')

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('bom-twice.json')
        failure.message.contains(MARK_MESSAGE)

        where:
        method << ['dataReply', 'responseReply']
    }

    void "a decoder reads the first value and ignores the text after it, as the client does with a response"() {
        expect:
        decodeData(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-data-twice.json') == [id: '1', note: 'a']
        decodeResponse(getOrder, mapper, GraphQLFixturesSpec, DIR + 'order-response-trailing.json').data == [id: '1', note: null]
    }

    void "a name that does not name a file is refused: empty, a slash, or a name that ends in a slash"() {
        when:
        invoke(method, name)

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains("\"${name}\"")
        failure.message.contains('does not name a file')

        where:
        [method, name] << [['resource', 'decodeData', 'decodeResponse', 'dataReply', 'responseReply'],
                           ['', '/', 'fixtures-data/', '/io/micronaut/graphql/tools/client/testing/fixtures-data/']].combinations()
    }

    void "a name that is a directory of a directory class path is refused, and the message names it"() {
        when:
        invoke(method, name)

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains(shown)
        failure.message.contains('is a directory')

        where:
        [method, name, shown] << [['resource', 'decodeData', 'decodeResponse', 'dataReply', 'responseReply'],
                                  [['fixtures-data', 'io/micronaut/graphql/tools/client/testing/fixtures-data'],
                                   ['/io', 'io'],
                                   ['/io/micronaut', 'io/micronaut'],
                                   ['.', '"."'],
                                   ['..', '".."'],
                                   ['fixtures-data/.', '"fixtures-data/."'],
                                   ['fixtures-data/..', '"fixtures-data/.."'],
                                   ['/io/micronaut/..', '"/io/micronaut/.."']]].combinations().collect { [it[0], it[1][0], it[1][1]] }
    }

    void "a name whose last segment is a dot is refused before the class path is asked, as a name that is a directory"() {
        when:
        resource(GraphQLFixturesSpec, name)

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains("\"${name}\"")
        failure.message.contains('is a directory')

        where:
        name << ['.', '..', 'a/.', 'a/..', '/.', '/..', '/io/micronaut/graphql/.', 'absent/..']
    }

    void "a dot inside a file name is not a dot segment"() {
        expect:
        resource(GraphQLFixturesSpec, DIR + 'order-data.json').contains('"id": "1"')

        when:
        resource(GraphQLFixturesSpec, DIR + '.absent')

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('is not on the class path')
    }

    private Class<?> anchorOverJar(Path jar) {
        loader.addURL(jar.toUri().toURL())
        loader.parseClass('class JarAnchor { }')
    }

    private Path jarOf(String name, Map<String, String> entries) {
        def jar = tempDir.resolve(name)
        new JarOutputStream(new FileOutputStream(jar.toFile())).withCloseable { out ->
            entries.each { entry, text ->
                out.putNextEntry(new JarEntry(entry))
                if (!entry.endsWith('/')) {
                    out.write(text.getBytes('UTF-8'))
                }
                out.closeEntry()
            }
        }
        jar
    }

    void "a fixture in a jar is read, and the name of a directory entry of the jar is refused"() {
        given:
        def anchor = anchorOverJar(jarOf('with-directories.jar',
                ['jar-data/': '', 'jar-data/inner/': '', 'jar-data/inner/value.json': '{"order": {"id": "9"}}', 'jar-data/value.json': '7']))

        expect:
        resource(anchor, 'jar-data/value.json') == '7'
        decodeData(getOrder, mapper, anchor, 'jar-data/inner/value.json') == [id: '9']

        when:
        resource(anchor, name)

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('is a directory')
        failure.message.contains(name.replaceAll('^/', ''))

        where:
        name << ['jar-data', 'jar-data/inner', '/jar-data/inner']
    }

    void "a name that exists in a jar only as the prefix of an entry is not found, and is not a directory"() {
        given:
        def anchor = anchorOverJar(jarOf('bare.jar', ['bare-data/inner/value.json': '7']))

        expect:
        resource(anchor, 'bare-data/inner/value.json') == '7'

        when:
        resource(anchor, name)

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('is not on the class path')
        failure.message.contains(name.replaceAll('^/', ''))

        where:
        name << ['bare-data', 'bare-data/inner', '/bare-data']
    }

    void "an anchor in the unnamed package reads next to the root of the class path, and a message shows its name as given"() {
        given:
        def anchor = loader.parseClass('class UnnamedAnchor { }')

        expect:
        anchor.packageName == ''
        resource(anchor, 'unnamed-package-fixture.json').contains('in the unnamed package')

        when:
        resource(anchor, 'absent.json')

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('the fixture "absent.json" is not on the class path')
        !failure.message.contains('"/absent.json"')
    }

    void "a missing fixture fails where the reply is built"() {
        when:
        dataReply(getOrder, mapper, GraphQLFixturesSpec, DIR + 'absent.json')

        then:
        thrown(IllegalArgumentException)
    }

    void "a null argument is a null pointer failure"() {
        when:
        call.call()

        then:
        thrown(NullPointerException)

        where:
        call << [
                { resource(null, 'a.json') },
                { resource(GraphQLFixturesSpec, null) },
                { decodeData(null, null, GraphQLFixturesSpec, 'a.json') },
                { dataReply(new TestOperation('A'), null, GraphQLFixturesSpec, 'a.json') },
        ]
    }
}

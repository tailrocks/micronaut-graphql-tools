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
package io.micronaut.graphql.tools.codegen

import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import com.sun.net.httpserver.HttpServer
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant
import java.time.YearMonth

/**
 * The wire forms of the custom scalars of a client (#907): the golden output of two clients of one schema that map the scalars
 * differently, and the diagnostics of a mapping that cannot apply.
 */
class ClientScalarWireSpec extends Specification {

    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(ClientScalarWireSpec.getResource('/schema/client-scalars').toURI())
    static final Path SHADOW_FIXTURE = Paths.get(ClientScalarWireSpec.getResource('/schema/client-scalar-shadow').toURI())

    static final long BIG = 9007199254740993L
    static final int MAX_BIG_NUMBER_DIGITS = 512

    @TempDir Path dir

    @Shared List<GeneratedFile> first
    @Shared List<GeneratedFile> second
    @Shared Map<String, ClientCompilation.Result> compiled = [:]
    @Shared SyntheticServer server

    def setupSpec() {
        first = generate('com.example.first', [Decimal: 'java.math.BigDecimal', Big: 'java.lang.Long', Moment: 'java.time.Instant'], [:])
        second = generate('com.example.second', [Decimal: 'java.math.BigDecimal', Big: 'java.math.BigInteger', Moment: 'java.time.Instant'],
                [Decimal: 'NUMBER', Big: 'STRING', Moment: 'EPOCH_MILLIS'])
    }

    def cleanupSpec() {
        server?.close()
    }

    def "the first client writes the presets of the scalars"() {
        expect:
        new GoldenFiles().assertMatches('client-scalars-first', first)
    }

    def "the second client of the same schema maps the same scalars to other classes and wire forms"() {
        expect:
        new GoldenFiles().assertMatches('client-scalars-second', second)
    }

    def "each package has the codecs of its own mapping and its components name them"() {
        given:
        def firstFiles = first.collectEntries { [it.path(), it.content()] }
        def secondFiles = second.collectEntries { [it.path(), it.content()] }

        expect:
        firstFiles.keySet().findAll { it.endsWith('Wire.java') }*.split('/').collect { it.last() } as Set ==
                ['BigWire.java', 'DecimalWire.java', 'YearMonthWire.java'] as Set
        secondFiles.keySet().findAll { it.endsWith('Wire.java') }*.split('/').collect { it.last() } as Set ==
                ['BigWire.java', 'DecimalWire.java', 'MomentWire.java', 'YearMonthWire.java'] as Set
        firstFiles['com/example/first/model/BigWire.java'].contains('value >= -9007199254740991L')
        secondFiles['com/example/second/model/BigWire.java'].contains('encoder.encodeString(value.toString())')
        secondFiles['com/example/second/model/MomentWire.java'].contains('value.toEpochMilli()')
        firstFiles['com/example/first/model/EchoVariables.java'].contains('using = BigWire.class')
        secondFiles['com/example/second/model/EchoVariables.java'].contains('using = BigWire.class')
    }

    def "a wire form that the class of the scalar does not support is a client-scalar-conflict that names the option"() {
        when:
        def result = run('com.example', [Decimal: 'java.math.BigDecimal', Big: 'java.lang.Long', Moment: 'java.time.Instant'], [Moment: 'NUMBER'])

        then:
        result.diagnostics()*.code() == [Diagnostic.CLIENT_SCALAR_CONFLICT]
        result.diagnostics()[0].message().contains('scalarWireForms.Moment=NUMBER')
        result.diagnostics()[0].message().contains('java.time.Instant')
    }

    def "a class with no wire form at all is a client-scalar-conflict too"() {
        when:
        def result = run('com.example', [Decimal: 'java.math.BigDecimal', Big: 'java.util.UUID', Moment: 'java.time.Instant'], [Big: 'STRING'])

        then:
        result.diagnostics()*.code() == [Diagnostic.CLIENT_SCALAR_CONFLICT]
        result.diagnostics()[0].message().contains('scalarWireForms.Big=STRING')
        result.diagnostics()[0].message().contains('no wire form')
    }

    def "an unmapped custom scalar is reported with the option that maps it"() {
        when:
        def result = run('com.example', [Decimal: 'java.math.BigDecimal', Big: 'java.lang.Long'], [:])

        then:
        result.diagnostics()*.code() == [Diagnostic.UNMAPPED_SCALAR]
        result.diagnostics()[0].message().contains('typeMappings.Moment')
    }

    def "an entry for a scalar that no operation reaches is a warning"() {
        when:
        def result = run('com.example', [Decimal: 'java.math.BigDecimal', Big: 'java.lang.Long', Moment: 'java.time.Instant'], [Nowhere: 'STRING'])

        then:
        result.diagnostics()*.code() == [Diagnostic.UNUSED_SCALAR_WIRE_FORM]
        result.diagnostics()[0].message().contains('scalarWireForms.Nowhere')
    }

    def "an unknown wire form and a wire form in server mode are invalid options"() {
        expect:
        Options.builder().mode(Mode.CLIENT).packageName('a.b').scalarWireForms([Big: 'HEX']).build().validate()*.optionName() == ['scalarWireForms.Big']
        Options.builder().packageName('a.b').scalarWireForms([Big: 'STRING']).build().validate()*.optionName() == ['scalarWireForms']
    }

    def "the option keeps its form across the string map"() {
        given:
        def options = Options.builder().mode(Mode.CLIENT).packageName('a.b').scalarWireForms([Big: 'STRING', Moment: 'EPOCH_SECONDS']).build()

        expect:
        options.toMap()['scalarWireForms.Big'] == 'STRING'
        Options.fromMap(options.toMap()).options() == options
    }

    private static List<GeneratedFile> generate(String packageName, Map<String, String> mappings, Map<String, String> forms) {
        def result = run(packageName, mappings, forms)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }

    private static GenerationResult run(String packageName, Map<String, String> mappings, Map<String, String> forms) {
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withSchemaDirectory(FIXTURE)
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName(packageName).typeMappings(mappings).scalarWireForms(forms).build())
                .build().generate()
    }

    def "a Java caller writes and reads the scalars of the first client against an embedded server"() {
        given:
        def loader = compilation('first').isolated()
        def reading = withMapper(loader) { mapper ->
            loader.loadClass('com.example.caller.ScalarCaller').echo(mapper, server().url, YearMonth.of(2024, 3), new BigDecimal('1234.50'), BIG,
                    Instant.parse('2020-01-02T03:04:05Z'), [YearMonth.of(2024, 4), YearMonth.of(2024, 5)])
        }

        expect: 'the values come back as they were sent'
        reading.month() == YearMonth.of(2024, 3)
        reading.amount() == new BigDecimal('1234.50')
        reading.big() == BIG
        reading.moment() == Instant.parse('2020-01-02T03:04:05Z')
        reading.months() == [YearMonth.of(2024, 4), YearMonth.of(2024, 5)]

        and: 'a year and month, a decimal and a Long that a JavaScript number cannot hold are strings on the wire, the date is ISO text'
        server().sent('month') == '"2024-03"'
        server().sent('amount') == '"1234.50"'
        server().sent('big') == '"9007199254740993"'
        server().sent('moment') == '"2020-01-02T03:04:05Z"'
        server().sent('months') == '["2024-04","2024-05"]'
    }

    def "a Kotlin caller writes and reads the scalars of the first client against an embedded server"() {
        given:
        def java = compilation('first')
        def kotlin = KotlinCompilation.compile(dir, ['KotlinScalarCaller.kt': resource('KotlinScalarCaller.kt')], java.classes)
        assert kotlin.success, kotlin.output
        def stdlib = System.getProperty('codegen.kotlin.compiler').split(File.pathSeparator).findAll { new File(it).name.startsWith('kotlin-stdlib') }
                .collect { new File(it).toURI().toURL() }
        def loader = new URLClassLoader(([kotlin.classes.toUri().toURL()] + stdlib) as URL[], java.isolated())

        when:
        def reading = withMapper(loader) { mapper ->
            loader.loadClass('com.example.caller.KotlinScalarCaller').echo(mapper, server().url, YearMonth.of(2025, 12), new BigDecimal('0.10'), BIG,
                    Instant.parse('2021-06-07T08:09:10Z'), [YearMonth.of(2026, 1)])
        }
        def stored = withMapper(loader) { mapper ->
            loader.loadClass('com.example.caller.KotlinScalarCaller').store(mapper, server().url, YearMonth.of(2025, 11), 42L)
        }

        then:
        reading.month() == YearMonth.of(2025, 12)
        reading.amount() == new BigDecimal('0.10')
        reading.big() == BIG
        reading.moment() == Instant.parse('2021-06-07T08:09:10Z')
        stored.month() == YearMonth.of(2025, 11)
        stored.big() == 42L

        and: 'a Long that a JavaScript number holds exactly is a number, inside an input object too'
        server().sent('input') == '{"month":"2025-11","big":42}'
    }

    def "a Groovy caller writes and reads the scalars of the first client against an embedded server"() {
        given:
        def loader = compilation('first').isolated()
        def inputValue = loader.loadClass('io.micronaut.graphql.tools.client.InputValue')
        def echo = loader.loadClass('com.example.first.model.Echo')
        def variables = loader.loadClass('com.example.first.model.EchoVariables')
        def request = echo.getConstructor(variables).newInstance(variables.constructors[0].newInstance(YearMonth.of(2020, 2), new BigDecimal('12345678901234567890.123456789'),
                -BIG, Instant.parse('1999-12-31T23:59:59.123Z'), inputValue.omitted()))

        when:
        def response = withMapper(loader) { mapper ->
            def reply = post(request.encodeRequest(mapper))
            request.decodeResponse(mapper, reply).dataOrThrow()
        }

        then: 'a decimal keeps every digit, the Long is below the range and written as a string, and an omitted list is left out'
        response.amount() == new BigDecimal('12345678901234567890.123456789')
        response.big() == -BIG
        response.moment() == Instant.parse('1999-12-31T23:59:59.123Z')
        response.months() == null
        server().sent('amount') == '"12345678901234567890.123456789"'
        server().sent('big') == '"-9007199254740993"'
        server().sent('months') == null
    }

    def "a Long with the number form writes the exact JSON number where the preset writes a string beyond 2^53 - 1"() {
        given:
        def files = generate('com.example.number', [Decimal: 'java.math.BigDecimal', Big: 'java.lang.Long', Moment: 'java.time.Instant'], [Big: 'NUMBER'])
        def numbers = ClientCompilation.checked(dir, files, [:], FIXTURE)
        assert numbers.success, numbers.toString()
        def loader = numbers.isolated()
        def inputValue = loader.loadClass('io.micronaut.graphql.tools.client.InputValue')
        def echo = loader.loadClass('com.example.number.model.Echo')
        def variables = loader.loadClass('com.example.number.model.EchoVariables')
        def request = echo.getConstructor(variables).newInstance(variables.constructors[0].newInstance(YearMonth.of(2020, 2), BigDecimal.ONE,
                BIG, Instant.EPOCH, inputValue.omitted()))

        when:
        withMapper(loader) { mapper -> post(request.encodeRequest(mapper)) }

        then: 'the number form writes the digits without quotes; the preset writes them quoted, as the test above checks'
        server().sent('big') == '9007199254740993'
    }

    def "the second client of the same schema writes numbers and epoch milliseconds, and reads them back"() {
        given:
        def loader = compilation('second').isolated()
        def inputValue = loader.loadClass('io.micronaut.graphql.tools.client.InputValue')
        def echo = loader.loadClass('com.example.second.model.Echo')
        def variables = loader.loadClass('com.example.second.model.EchoVariables')
        def request = echo.getConstructor(variables).newInstance(variables.constructors[0].newInstance(YearMonth.of(2020, 2), new BigDecimal('1234.50'),
                new BigInteger('9007199254740993'), Instant.parse('2020-01-02T03:04:05.006Z'), inputValue.of([YearMonth.of(2021, 1)])))

        when:
        def response = withMapper(loader) { mapper -> request.decodeResponse(mapper, post(request.encodeRequest(mapper))).dataOrThrow() }

        then:
        response.amount() == new BigDecimal('1234.50')
        response.big() == new BigInteger('9007199254740993')
        response.moment() == Instant.parse('2020-01-02T03:04:05.006Z')
        response.months() == [YearMonth.of(2021, 1)]

        and: 'the decimal is a number, the big integer a string and the moment the milliseconds since the epoch'
        def wire = server().lastBody
        wire.contains('"amount":1234.50')
        wire.contains('"big":"9007199254740993"')
        wire.contains('"moment":1577934245006')
        wire.contains('"month":"2020-02"')
    }

    def "a codec reads the other token of its wire form and fails with the name of the class on a value that is not one"() {
        given:
        def loader = compilation('first').isolated()
        def echo = loader.loadClass('com.example.first.model.Echo')
        def variables = loader.loadClass('com.example.first.model.EchoVariables')
        def request = echo.getConstructor(variables).newInstance(variables.constructors[0].newInstance(YearMonth.of(2020, 2), BigDecimal.ONE, 1L, Instant.EPOCH, null))

        when:
        def numbers = withMapper(loader) { mapper ->
            request.decodeResponse(mapper, '{"data":{"echo":{"month":"2020-02","amount":1.10,"big":9007199254740993,"moment":"1970-01-01T00:00:00Z","months":["2020-03",null]}}}').dataOrThrow()
        }

        then: 'a number is read as a decimal and a Long, a null element stays null'
        numbers.amount() == new BigDecimal('1.10')
        numbers.big() == BIG
        numbers.months() == [YearMonth.of(2020, 3), null]

        when:
        withMapper(loader) { mapper ->
            request.decodeResponse(mapper, '{"data":{"echo":{"month":"March","amount":"1","big":"1","moment":"1970-01-01T00:00:00Z"}}}').dataOrThrow()
        }

        then:
        def e = thrown(Exception)
        generateMessage(e).contains('java.time.YearMonth')
    }

    @Unroll
    def "a generated #className codec accepts #tokenForm #notation input at the digit limit and rejects one more digit"() {
        given:
        def loader = compilation('second').isolated()
        def responseType = loader.loadClass('com.example.second.model.EchoEcho')
        def field = className == 'java.math.BigDecimal' ? 'amount' : 'big'
        def withinLimit
        def overLimit
        if (className == 'java.math.BigDecimal') {
            withinLimit = notation == 'exponent' ? '1e' + ('0' * (MAX_BIG_NUMBER_DIGITS - 1)) : '-1.' + ('0' * (MAX_BIG_NUMBER_DIGITS - 1))
            overLimit = notation == 'exponent' ? '1e' + ('0' * MAX_BIG_NUMBER_DIGITS) : '-1.' + ('0' * MAX_BIG_NUMBER_DIGITS)
        } else if (notation == 'unicode') {
            withinLimit = '９' * MAX_BIG_NUMBER_DIGITS
            overLimit = '９' * (MAX_BIG_NUMBER_DIGITS + 1)
        } else {
            withinLimit = '-' + ('9' * MAX_BIG_NUMBER_DIGITS)
            overLimit = '-' + ('9' * (MAX_BIG_NUMBER_DIGITS + 1))
        }
        def encoded = { String value -> tokenForm == 'string' ? '"' + value + '"' : value }
        def response = { String value ->
            String amount = field == 'amount' ? encoded(value) : '1.0'
            String big = field == 'big' ? encoded(value) : '1'
            '{"month":"2020-02","amount":' + amount + ',"big":' + big +
                    ',"moment":0,"months":[]}'
        }

        when:
        def result = withMapper(loader) { mapper ->
            def withinLimitValue = mapper.readValue(response(withinLimit), responseType)
            def failure
            try {
                mapper.readValue(response(overLimit), responseType)
            } catch (Exception e) {
                failure = e
            }
            [withinLimitValue: withinLimitValue, failure: failure,
             failureMessage: failure == null ? '' : generateMessage(failure)]
        }

        then:
        result.withinLimitValue.class.getMethod(field).invoke(result.withinLimitValue) ==
                (className == 'java.math.BigDecimal' ? new BigDecimal(withinLimit) : new BigInteger(withinLimit))
        result.failure != null
        result.failure?.class?.name == 'io.micronaut.serde.exceptions.SerdeException'
        result.failureMessage.contains(className)
        result.failureMessage.contains('512 decimal digits')

        where:
        className              | tokenForm | notation
        'java.math.BigDecimal' | 'number'  | 'fraction'
        'java.math.BigDecimal' | 'string'  | 'fraction'
        'java.math.BigDecimal' | 'string'  | 'exponent'
        'java.math.BigInteger' | 'number'  | 'integer'
        'java.math.BigInteger' | 'string'  | 'integer'
        'java.math.BigInteger' | 'string'  | 'unicode'
    }

    def "a generated big number codec compiles beside model enums named Character and java"() {
        given:
        def generated = GraphQLCodeGenerator.builder().withOutputDirectory(dir.resolve('unused')).withSchemaDirectory(SHADOW_FIXTURE)
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example.shadow')
                        .typeMappings([Big: 'java.math.BigInteger']).build())
                .build().generate()
        assert generated.files().any { it.path() == 'com/example/shadow/model/Character.java' }

        when:
        def compiled = ClientCompilation.checked(dir, generated.files(), [:], SHADOW_FIXTURE)

        then:
        compiled.success
        compiled.errors.empty
    }

    @Unroll
    def "the default STRING codec rejects compact #sign exponents read from a #tokenForm token"() {
        given:
        def loader = compilation('first').isolated()
        def responseType = loader.loadClass('com.example.first.model.EchoEcho')
        def encodedAmount = tokenForm == 'quoted' ? '"' + exponent + '"' : exponent
        def response = '{"month":"2020-02","amount":' + encodedAmount +
                ',"big":1,"moment":"1970-01-01T00:00:00Z","months":[]}'

        when:
        def result = withMapper(loader) { mapper ->
            try {
                mapper.readValue(response, responseType)
            } catch (Exception e) {
                return [failure: e, failureMessage: generateMessage(e)]
            }
            [failure: null, failureMessage: '']
        }

        then:
        result.failure?.class?.name == 'io.micronaut.serde.exceptions.SerdeException'
        result.failureMessage.contains('java.math.BigDecimal')
        result.failureMessage.contains('512')

        where:
        tokenForm | sign       | exponent
        'quoted'  | 'positive' | '1e+1024'
        'number'  | 'positive' | '1e+1024'
        'quoted'  | 'negative' | '1e-1024'
        'number'  | 'negative' | '1e-1024'
    }

    @Unroll
    def "the default STRING codec handles the #boundary expanded BigDecimal digit count"() {
        given:
        def loader = compilation('first').isolated()
        def echo = loader.loadClass('com.example.first.model.Echo')
        def variables = loader.loadClass('com.example.first.model.EchoVariables')
        def inputValue = loader.loadClass('io.micronaut.graphql.tools.client.InputValue')
        def value = new BigDecimal(valueText)
        def requestVariables = variables.constructors[0].newInstance(YearMonth.of(2020, 2), value, 1L, Instant.EPOCH, inputValue.omitted())
        def request = echo.getConstructor(variables).newInstance(requestVariables)

        when:
        def result = withMapper(loader) { mapper ->
            try {
                byte[] bytes = request.encodeRequest(mapper)
                String json = new String(bytes, java.nio.charset.StandardCharsets.UTF_8)
                String variableJson = SyntheticServer.raw(json, 'variables')
                String token = SyntheticServer.raw(variableJson, 'amount')
                String plain = token != null && token.length() >= 2 ? token.substring(1, token.length() - 1) : null
                String exactPlain = value.toPlainString()
                [failure: null,
                 failureMessage: '',
                 failureTypes: [],
                 quoted: token != null && token.startsWith('"') && token.endsWith('"'),
                 exactPlainOutput: plain != null && plain == exactPlain,
                 digitCount: plain == null ? -1 : plain.replaceAll('[^0-9]', '').length()]
            } catch (Exception e) {
                def failureTypes = []
                for (Throwable cause = e; cause != null; cause = cause.cause) {
                    failureTypes << cause.class.name
                }
                [failure: e, failureMessage: generateMessage(e), failureTypes: failureTypes, quoted: false,
                 exactPlainOutput: false, digitCount: -1]
            }
        }

        then:
        if (accepted) {
            assert result.failure == null
            assert result.quoted
            assert result.exactPlainOutput
            assert result.digitCount == expectedDigits
        } else {
            assert result.failure?.class?.name == 'io.micronaut.graphql.tools.client.exceptions.GraphQLClientException'
            assert result.failureTypes.contains('io.micronaut.serde.exceptions.SerdeException')
            assert result.failureMessage.contains('java.math.BigDecimal')
            assert result.failureMessage.contains('512')
        }

        where:
        boundary                     | valueText | accepted | expectedDigits
        'positive boundary'          | '1e+511'  | true     | 512
        'negative boundary'          | '1e-511'  | true     | 512
        'positive overflow'          | '1e+512'  | false    | 513
        'negative overflow'          | '1e-512'  | false    | 513
        'large positive overflow'    | '1e+1024' | false    | 1025
        'large negative overflow'    | '1e-1024' | false    | 1025
        'negative scale zero'        | '0e+600'  | true     | 1
        'positive scale zero boundary' | '0e-511' | true     | 512
        'positive scale zero overflow' | '0e-512' | false    | 513
    }

    private static String generateMessage(Throwable e) {
        def messages = []
        for (Throwable t = e; t != null; t = t.cause) {
            messages << t.message
        }
        messages.join(' / ')
    }

    private ClientCompilation.Result compilation(String client) {
        compiled.computeIfAbsent(client) {
            def files = client == 'first' ? first : second
            def extra = client == 'first' ? ['com/example/caller/ScalarCaller.java': resource('ScalarCaller.java')] : [:]
            def result = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-scalars-' + client), files, extra, FIXTURE)
            assert result.success, result.toString()
            result
        }
    }

    private SyntheticServer server() {
        if (server == null) {
            server = new SyntheticServer()
        }
        server
    }

    private String post(byte[] body) {
        def connection = new URL(server().url).openConnection()
        connection.doOutput = true
        connection.setRequestProperty('Content-Type', 'application/json')
        connection.outputStream.withCloseable { it.write(body) }
        connection.inputStream.text
    }

    private static <T> T withMapper(ClassLoader loader, Closure<T> action) {
        def contextLoader = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def context = loader.loadClass('io.micronaut.context.ApplicationContext').builder().classLoader(loader).start()
        try {
            action.call(context.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper')))
        } finally {
            context.close()
            Thread.currentThread().contextClassLoader = contextLoader
        }
    }

    private static String resource(String name) {
        ClientScalarWireSpec.getResourceAsStream("/client-scalar-callers/${name}").text
    }

    /** A server that answers every operation with the variables that it received, as the fields of the result. */
    static class SyntheticServer implements Closeable {

        private final HttpServer http = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        volatile String lastBody

        SyntheticServer() {
            http.createContext('/graphql') { exchange ->
                lastBody = exchange.requestBody.getText('UTF-8')
                String input = sent('input')
                String data = input != null
                        ? '{"store":{"month":' + (raw(input, 'month') ?: 'null') + ',"big":' + (raw(input, 'big') ?: 'null') + '}}'
                        : '{"echo":{' + ['month', 'amount', 'big', 'moment', 'months'].collect { '"' + it + '":' + (sent(it) ?: 'null') }.join(',') + '}}'
                byte[] out = ('{"data":' + data + '}').getBytes('UTF-8')
                exchange.responseHeaders.add('Content-Type', 'application/json')
                exchange.sendResponseHeaders(200, out.length)
                exchange.responseBody.withCloseable { it.write(out) }
            }
            http.start()
        }

        String getUrl() {
            "http://127.0.0.1:${http.address.port}/graphql"
        }

        /** The JSON text of a variable of the last request, or null when the request left it out. */
        String sent(String name) {
            raw(raw(lastBody, 'variables'), name)
        }

        // the text of the value of a key: a string, a structure up to its closing bracket, or a literal
        private static String raw(String json, String key) {
            if (json == null) {
                return null
            }
            int at = json.indexOf('"' + key + '":')
            if (at < 0) {
                return null
            }
            int start = at + key.length() + 3
            char first = json.charAt(start)
            int end = start
            if (first == (char) '"') {
                end = start + 1
                while (json.charAt(end) != (char) '"') {
                    end += json.charAt(end) == (char) '\\' ? 2 : 1
                }
                end++
            } else if (first == (char) '{' || first == (char) '[') {
                int depth = 0
                boolean quoted = false
                for (; end < json.length(); end++) {
                    char c = json.charAt(end)
                    if (c == (char) '"') {
                        quoted = !quoted
                    } else if (!quoted && (c == (char) '{' || c == (char) '[')) {
                        depth++
                    } else if (!quoted && (c == (char) '}' || c == (char) ']') && --depth == 0) {
                        end++
                        break
                    }
                }
            } else {
                while (json.charAt(end) != (char) ',' && json.charAt(end) != (char) '}') {
                    end++
                }
            }
            json.substring(start, end)
        }

        @Override
        void close() {
            http.stop(0)
        }
    }
}

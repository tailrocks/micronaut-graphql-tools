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
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth

/**
 * The option {@code scalarCompatibility}: the date and time scalars of a client have the wire of a server that sets
 * {@code micronaut.graphql.tools.scalars.compatibility=graphql-java-datetime}. A generated client runs against the scalars of the library
 * in graphql-java, with and without the profile, and with the zone conversion of the server.
 */
class ClientDateTimeCompatibilitySpec extends Specification {

    static final Path FIXTURE = Paths.get(ClientDateTimeCompatibilitySpec.getResource('/schema/client-datetime').toURI())
    static final String PACKAGE = 'com.example.compat'

    static final String SERVER = '''
        package com.example;

        import graphql.ExecutionInput;
        import graphql.ExecutionResult;
        import graphql.GraphQL;
        import graphql.schema.idl.RuntimeWiring;
        import graphql.schema.idl.SchemaGenerator;
        import graphql.schema.idl.SchemaParser;
        import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;
        import io.micronaut.serde.ObjectMapper;
        import java.util.HashMap;
        import java.util.LinkedHashMap;
        import java.util.List;
        import java.util.Map;

        @Controller("/datetime")
        public class DateTimeServer {
            private static final String SDL = """
        @@SDL@@
        """;
            private final ObjectMapper mapper;
            private final GraphQL graphql;

            public DateTimeServer(ObjectMapper mapper, List<GraphQLScalarMapping> scalars) {
                this.mapper = mapper;
                RuntimeWiring.Builder wiring = RuntimeWiring.newRuntimeWiring();
                for (GraphQLScalarMapping scalar : scalars) {
                    if (SDL.contains("scalar " + scalar.getName() + "\\n")) {
                        wiring.scalar(scalar.getScalarType());
                    }
                }
                wiring.type("Query", type -> type
                        .dataFetcher("echo", env -> new HashMap<>(env.getArguments()))
                        .dataFetcher("wallClock", env -> String.valueOf((Object) env.getArgument("dateTime"))));
                this.graphql = GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(SDL), wiring.build())).build();
            }

            @Post(produces = "application/json")
            public String post(@Body String body) throws Exception {
                Map<?, ?> request = mapper.readValue(body, Map.class);
                Map<String, Object> variables = new LinkedHashMap<>();
                if (request.get("variables") instanceof Map<?, ?> given) {
                    given.forEach((key, value) -> variables.put((String) key, value));
                }
                ExecutionResult result = graphql.execute(ExecutionInput.newExecutionInput().query((String) request.get("query")).variables(variables).build());
                return mapper.writeValueAsString(result.toSpecification());
            }
        }
    '''

    @TempDir @Shared Path sharedDir

    @Shared List<GeneratedFile> compat
    @Shared ClientCompilation.Result compiled
    @Shared ClassLoader loader
    @Shared ClassLoader previous
    @Shared Map<String, Object> servers = [:]

    def setupSpec() {
        compat = generate(Options.builder().mode(Mode.CLIENT).packageName(PACKAGE).scalarCompatibility(ScalarCompatibility.GRAPHQL_JAVA_DATETIME).build())
        def sdl = new File(FIXTURE.toFile(), 'schema.graphqls').text
        compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-datetime'), compat,
                ['com/example/DateTimeServer.java': SERVER.replace('@@SDL@@', sdl)], FIXTURE)
        assert compiled.success: compiled.toString()
    }

    def cleanupSpec() {
        servers.values().each { it.context.close() }
        if (previous != null) {
            Thread.currentThread().contextClassLoader = previous
        }
    }

    def "the generated client of the profile matches its snapshot"() {
        expect:
        new GoldenFiles().assertMatches('client-datetime-compat', compat)
    }

    def "the profile gives the date and time classes the wire of graphql-java-datetime and the scalar Date its class"() {
        given:
        def files = compat.collectEntries { [it.path(), it.content()] }
        def wires = { Map<String, String> generated -> generated.keySet().findAll { it.endsWith('Wire.java') }*.split('/').collect { it.last() } as Set }

        expect: 'a LocalDateTime and a Date are an instant in UTC, and the other classes are ISO text whatever the serialization settings'
        wires(files) == ['DateWire.java', 'DurationWire.java', 'LocalDateTimeWire.java', 'LocalDateWire.java', 'LocalTimeWire.java',
                         'OffsetDateTimeWire.java', 'YearMonthWire.java'] as Set
        files['com/example/compat/model/LocalDateTimeWire.java'].contains('ISO_INSTANT')
        files['com/example/compat/model/DateWire.java'].contains('Date.from')
        files['META-INF/micronaut-graphql-tools/type-mappings.properties'].contains('Date=java.util.Date')
    }

    def "without the profile nothing of it applies: Date is a custom scalar that needs a class, and a scalar of java.util.Date has no codec"() {
        given:
        def mapped = generate(Options.builder().mode(Mode.CLIENT).packageName(PACKAGE).typeMappings([Date: 'java.util.Date']).build())
                .collectEntries { [it.path(), it.content()] }
        def unmapped = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withSchemaDirectory(FIXTURE)
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName(PACKAGE).build()).build().generate()
        def withForm = generate(Options.builder().mode(Mode.CLIENT).packageName(PACKAGE).typeMappings([Date: 'java.util.Date'])
                .scalarWireForms([Date: 'UTC_INSTANT']).build()).collectEntries { [it.path(), it.content()] }

        expect: 'a class that no preset gives is a codec only when scalarWireForms names the form, and only YearMonth has one'
        mapped.keySet().findAll { it.endsWith('Wire.java') }*.split('/').collect { it.last() } as Set == ['YearMonthWire.java'] as Set
        !mapped.keySet().any { it.endsWith('LocalDateTimeWire.java') || it.endsWith('DateWire.java') }
        withForm.keySet().any { it.endsWith('/DateWire.java') }

        and: 'Date has no preset: the scalar of the schema is unmapped, as before'
        unmapped.diagnostics()*.code() == [Diagnostic.UNMAPPED_SCALAR]
        unmapped.diagnostics()[0].message().contains("'Date'")
    }

    def "an entry of scalarWireForms wins over the profile for its scalar"() {
        given:
        def files = generate(Options.builder().mode(Mode.CLIENT).packageName(PACKAGE).scalarCompatibility(ScalarCompatibility.GRAPHQL_JAVA_DATETIME)
                .scalarWireForms([LocalDateTime: 'STRING']).build()).collectEntries { [it.path(), it.content()] }

        expect:
        !files['com/example/compat/model/LocalDateTimeWire.java'].contains('ISO_INSTANT.format')
        files['com/example/compat/model/DateWire.java'].contains('Date.from')
    }

    def "the option needs the mode CLIENT, keeps its form across the string map and rejects an unknown value"() {
        given:
        def options = Options.builder().mode(Mode.CLIENT).packageName('a.b').scalarCompatibility(ScalarCompatibility.GRAPHQL_JAVA_DATETIME).build()

        expect:
        Options.builder().packageName('a.b').scalarCompatibility(ScalarCompatibility.GRAPHQL_JAVA_DATETIME).build().validate()*.optionName() == ['scalarCompatibility']
        options.validate().empty
        options.toMap()['scalarCompatibility'] == 'GRAPHQL_JAVA_DATETIME'
        Options.fromMap(options.toMap()).options() == options
        !Options.builder().mode(Mode.CLIENT).packageName('a.b').build().toMap().containsKey('scalarCompatibility')
        Options.fromMap([mode: 'CLIENT', packageName: 'a.b', scalarCompatibility: 'GJD']).diagnostics()*.optionName() == ['scalarCompatibility']
    }

    def "a client sends the wire of the profile and reads the answer of a server with the profile"() {
        given:
        def reading = values()

        when:
        def sent = new String(request('Echo', reading).encodeRequest(mapper('compat')), 'UTF-8')
        def reply = post('compat', request('Echo', reading))

        then: 'the client writes the text that graphql-java-datetime writes'
        sent.contains('"date":"2026-12-24"')
        sent.contains('"dateTime":"2026-12-24T10:15:30.120Z"')
        sent.contains('"time":"10:15:30"')
        sent.contains('"offsetDateTime":"2026-12-24T10:15:30+01:00"')
        sent.contains('"month":"2026-12"')
        sent.contains('"duration":"PT1H30M"')
        sent.contains('"moment":"2026-12-24T10:15:30.250Z"')

        and: 'the server of the profile writes the same text back'
        reply.text.contains('"dateTime":"2026-12-24T10:15:30.120Z"')
        reply.text.contains('"moment":"2026-12-24T10:15:30.250Z"')

        and: 'every value comes back as it was sent'
        reply.data.date() == reading.date
        reply.data.dateTime() == reading.dateTime
        reply.data.time() == reading.time
        reply.data.offsetDateTime() == reading.offsetDateTime
        reply.data.month() == reading.month
        reply.data.duration() == reading.duration
        reply.data.moment() == reading.moment
    }

    def "with the zone conversion of the server a value that the client sends is the wall clock of the server zone, and comes back unchanged"() {
        given:
        def reading = values()

        when:
        def wall = post('zone', request('WallClock', [dateTime: reading.dateTime]))
        def echoed = post('zone', request('Echo', reading))

        then: 'Europe/Paris is one hour ahead of UTC in December, so the server holds 11:15:30.12'
        wall.data == '2026-12-24T11:15:30.120'

        and: 'the server converts back on write, so the client reads the value that it sent'
        echoed.data.dateTime() == reading.dateTime
        echoed.text.contains('"dateTime":"2026-12-24T10:15:30.120Z"')

        and: 'a server without the conversion holds the wall clock of the text'
        post('compat', request('WallClock', [dateTime: reading.dateTime])).data == '2026-12-24T10:15:30.120'
    }

    def "the client reads the shapes of an instant that a graphql-java-datetime server answers to a LocalDateTime and to a Date"() {
        given:
        def echo = request('Echo', values())

        when:
        def read = { String dateTimeText, String momentText ->
            echo.decodeResponse(mapper('compat'), '{"data":{"echo":{"date":"2026-12-24","dateTime":"' + dateTimeText + '","time":"10:15:30",' +
                    '"offsetDateTime":"2026-12-24T10:15:30+01:00","month":"2026-12","duration":"PT1H","moment":"' + momentText + '"}}}').dataOrThrow()
        }
        def reading = read(dateTime, moment)

        then:
        reading.dateTime() == LocalDateTime.parse(local)
        reading.moment().toInstant().toString() == instant

        where:
        dateTime                    | moment                      | local                     | instant
        '2026-12-24T10:15:30Z'      | '2026-12-24T10:15:30Z'      | '2026-12-24T10:15:30'     | '2026-12-24T10:15:30Z'
        '2026-12-24T10:15:30.5Z'    | '2026-12-24T10:15:30.500Z'  | '2026-12-24T10:15:30.500' | '2026-12-24T10:15:30.500Z'
        '2026-12-24T10:15:30+02:00' | '2026-12-24T10:15:30+02:00' | '2026-12-24T08:15:30'     | '2026-12-24T08:15:30Z'
        '2026-12-24T10:15:30'       | '2026-12-24T10:15:30'       | '2026-12-24T10:15:30'     | '2026-12-24T10:15:30Z'
        '2026-12-24'                | '2026-12-24'                | '2026-12-24T00:00:00'     | '2026-12-24T00:00:00Z'
    }

    // ----- helpers

    private static Map<String, Object> values() {
        [date          : LocalDate.of(2026, 12, 24),
         dateTime      : LocalDateTime.of(2026, 12, 24, 10, 15, 30, 120_000_000),
         time          : LocalTime.of(10, 15, 30),
         offsetDateTime: OffsetDateTime.parse('2026-12-24T10:15:30+01:00'),
         month         : YearMonth.of(2026, 12),
         duration      : Duration.ofMinutes(90),
         moment        : new Date(1_798_107_330_250L)]
    }

    private Object request(String operation, Map<String, Object> variables) {
        server('compat')
        def type = loader.loadClass(PACKAGE + '.model.' + operation)
        def variablesType = loader.loadClass(PACKAGE + '.model.' + operation + 'Variables')
        def names = variablesType.recordComponents*.name
        type.getConstructor(variablesType).newInstance(variablesType.constructors[0].newInstance(names.collect { variables[it] } as Object[]))
    }

    private Object mapper(String name) {
        server(name).mapper
    }

    private Map post(String name, Object request) {
        def server = server(name)
        def connection = new URL(server.url).openConnection()
        connection.doOutput = true
        connection.setRequestProperty('Content-Type', 'application/json')
        connection.outputStream.withCloseable { it.write(request.encodeRequest(server.mapper)) }
        if (connection.responseCode >= 400) { throw new AssertionError('HTTP ' + connection.responseCode + ': ' + connection.errorStream?.text) }
        def text = connection.inputStream.text
        [text: text, data: request.decodeResponse(server.mapper, text).dataOrThrow()]
    }

    private Map server(String name) {
        servers.computeIfAbsent(name) {
            if (loader == null) {
                loader = compiled.isolated('codegen.client.scalars.server.classpath')
                previous = Thread.currentThread().contextClassLoader
                Thread.currentThread().contextClassLoader = loader
            }
            def prefix = 'micronaut.graphql.tools.'
            def properties = ['micronaut.server.port': -1, (prefix + 'eager-init'): false,
                              (prefix + 'scalars.compatibility'): 'graphql-java-datetime', (prefix + 'scalars.date.enabled'): true]
            if (name == 'zone') {
                properties += [(prefix + 'scalars.zone-conversion-enabled'): true, (prefix + 'scalars.zone'): 'Europe/Paris']
            }
            def application = loader.loadClass('io.micronaut.context.ApplicationContext')
            def embedded = application.run(loader.loadClass('io.micronaut.runtime.server.EmbeddedServer'), properties)
            [context: embedded.applicationContext, url: "http://localhost:${embedded.port}/datetime".toString(),
             mapper : embedded.applicationContext.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper'))]
        }
    }

    private static List<GeneratedFile> generate(Options options) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(FIXTURE).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }
}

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

import com.sun.net.httpserver.HttpServer
import io.micronaut.core.type.Argument
import io.micronaut.serde.ObjectMapper
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import javax.tools.ToolProvider
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The client options unmappedScalars and scalarCodecs (#970) and the lenient read of the date-time wire forms: the golden output, the
 * diagnostics, and Java, Kotlin and Groovy callers that write and read the scalars against an embedded server.
 */
class ClientScalarOptionsSpec extends Specification {

    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(ClientScalarOptionsSpec.getResource('/schema/client-scalar-options').toURI())

    static final Map<String, String> MAPPINGS = [Color: 'com.example.codec.Rgb', Stamp: 'java.time.OffsetDateTime', Local: 'java.time.LocalDateTime',
                                                 Moment: 'java.time.Instant', Zoned: 'java.time.ZonedDateTime']
    static final Map<String, String> CODECS = [Color: 'com.example.codec.RgbCodec']
    static final Map<String, String> FORMS = [Stamp: 'STRING', Local: 'STRING', Moment: 'STRING', Zoned: 'STRING']

    @TempDir Path dir

    @Shared ClientCompilation.Result compiled
    @Shared ServerHolder holder = new ServerHolder()

    def cleanupSpec() {
        holder.server?.close()
    }

    def "with OBJECT an unmapped scalar is Object with a warning, and a codec class and the date-time forms are generated"() {
        when:
        def result = run(MAPPINGS, UnmappedScalars.OBJECT, CODECS, FORMS)

        then:
        result.diagnostics()*.code() == [Diagnostic.UNMAPPED_SCALAR_OBJECT]
        result.diagnostics()[0].severity() == Diagnostic.Severity.WARNING
        result.diagnostics()[0].message().contains("'Blob'")
        new GoldenFiles().assertMatches('client-scalar-options-object', result.files())
    }

    def "by default an unmapped scalar is still the error"() {
        when:
        def result = run(MAPPINGS, UnmappedScalars.ERROR, CODECS, FORMS)

        then:
        result.diagnostics()*.code() == [Diagnostic.UNMAPPED_SCALAR]
        result.diagnostics()[0].severity() == Diagnostic.Severity.ERROR
        result.diagnostics()[0].message().contains('typeMappings.Blob')
        result.files().isEmpty()
    }

    def "a typeMappings entry for the scalar wins over OBJECT and has no warning"() {
        when:
        def result = run(MAPPINGS + [Blob: 'java.util.Map'], UnmappedScalars.OBJECT, CODECS, FORMS)

        then:
        result.diagnostics().isEmpty()
        result.files().find { it.path().endsWith('ItemItem.java') }.content().contains('@Nullable Map blob')
    }

    def "a scalarCodecs entry gives the codec bean its class and wins over scalarWireForms"() {
        when:
        def result = run(MAPPINGS, UnmappedScalars.OBJECT, CODECS, FORMS + [Color: 'STRING'])
        def wire = result.files().find { it.path().endsWith('ColorWire.java') }.content()

        then:
        result.diagnostics()*.code() == [Diagnostic.UNMAPPED_SCALAR_OBJECT]
        wire.contains('public final class ColorWire extends RgbCodec')
        wire.contains('@Singleton')
        result.files().find { it.path().endsWith('ItemVariables.java') }.content().contains('using = ColorWire.class')
    }

    def "the options are invalid in server mode or with a name that is not a class"() {
        expect:
        Options.builder().packageName('a.b').unmappedScalars(UnmappedScalars.OBJECT).build().validate()*.optionName() == ['unmappedScalars']
        Options.builder().packageName('a.b').scalarCodecs([Color: 'a.B']).build().validate()*.optionName() == ['scalarCodecs']
        Options.builder().mode(Mode.CLIENT).packageName('a.b').scalarCodecs([Color: 'not a class']).build().validate()*.optionName() == ['scalarCodecs.Color']
        Options.builder().mode(Mode.CLIENT).packageName('a.b').scalarCodecs([Color: 'a.B']).build().validate().isEmpty()
    }

    def "the options keep their form across the string map"() {
        given:
        def options = Options.builder().mode(Mode.CLIENT).packageName('a.b').unmappedScalars(UnmappedScalars.OBJECT).scalarCodecs([Color: 'a.B']).build()

        expect:
        options.toMap()['unmappedScalars'] == 'OBJECT'
        options.toMap()['scalarCodecs.Color'] == 'a.B'
        Options.fromMap(options.toMap()).options() == options
        !Options.builder().mode(Mode.CLIENT).packageName('a.b').build().toMap().containsKey('unmappedScalars')
    }

    def "a class that is not a ScalarCodec or has no public constructor is an invalid-scalar-codec that names the option"() {
        given:
        def classes = Files.createDirectories(dir.resolve('bad-classes'))
        def sources = [
                'bad/NotACodec.java': 'package bad; public class NotACodec { }',
                'bad/Hidden.java'   : 'package bad; public class Hidden extends io.micronaut.graphql.tools.client.ScalarCodec<String> { '
                        + 'public Hidden(String s) { super(String.class); } '
                        + 'protected void write(io.micronaut.serde.Encoder e, String v) { } '
                        + 'protected String read(io.micronaut.serde.Decoder d) { return null; } }',
                'bad/Fine.java'     : 'package bad; public class Fine extends io.micronaut.graphql.tools.client.ScalarCodec<String> { '
                        + 'public Fine() { super(String.class); } '
                        + 'protected void write(io.micronaut.serde.Encoder e, String v) { } '
                        + 'protected String read(io.micronaut.serde.Decoder d) { return null; } }']
        def files = sources.collect { name, text -> Files.writeString(Files.createDirectories(dir.resolve('bad-src').resolve(name).parent).resolve(name.split('/').last()), text).toFile() }
        def compiler = ToolProvider.systemJavaCompiler
        assert compiler.run(null, null, null, '-proc:none', '-cp', System.getProperty('codegen.client.runtime.classpath'), '-d', classes.toString(),
                *files*.absolutePath) == 0
        def dependencies = [classes] + System.getProperty('codegen.client.runtime.classpath').split(File.pathSeparator).collect { Paths.get(it) }

        when:
        def result = run(MAPPINGS, UnmappedScalars.OBJECT, [Color: 'bad.NotACodec', Local: 'bad.Hidden', Stamp: 'bad.Fine'], FORMS, dependencies)
        def errors = result.diagnostics().findAll { it.code() == Diagnostic.INVALID_SCALAR_CODEC }

        then:
        errors*.optionName() == ['scalarCodecs.Color', 'scalarCodecs.Local']
        errors[0].message().contains('bad.NotACodec') && errors[0].message().contains('does not extend ScalarCodec')
        errors[1].message().contains('no public constructor without parameters')
    }

    def "a Java caller writes and reads a codec class, a list and an Object scalar against an embedded server"() {
        given:
        def loader = compilation().isolated()
        def rgb = loader.loadClass('com.example.codec.Rgb')

        when:
        def item = withMapper(loader) { mapper ->
            loader.loadClass('com.example.caller.OptionsCaller').item(mapper, server().url, rgb.newInstance(255), [a: [1, 'x']],
                    [rgb.newInstance(1), rgb.newInstance(2)])
        }

        then:
        item.color() == rgb.newInstance(255)
        item.colors() == [rgb.newInstance(1), rgb.newInstance(2)]
        item.blob() == [a: [1, 'x']]

        and: 'the codec class wrote the strings, and the Object went out as the JSON that its value is'
        server().variable('color') == 'rgb(255)'
        server().variable('colors') == ['rgb(1)', 'rgb(2)']
        server().variable('blob') == [a: [1, 'x']]
    }

    def "a Kotlin caller writes and reads a codec class and an Object scalar against an embedded server"() {
        given:
        def java = compilation()
        def kotlin = KotlinCompilation.compile(dir, ['KotlinOptionsCaller.kt': resource('KotlinOptionsCaller.kt')], java.classes)
        assert kotlin.success, kotlin.output
        def stdlib = System.getProperty('codegen.kotlin.compiler').split(File.pathSeparator).findAll { new File(it).name.startsWith('kotlin-stdlib') }
                .collect { new File(it).toURI().toURL() }
        def loader = new URLClassLoader(([kotlin.classes.toUri().toURL()] + stdlib) as URL[], java.isolated())
        def rgb = loader.loadClass('com.example.codec.Rgb')

        when:
        def item = withMapper(loader) { mapper ->
            loader.loadClass('com.example.caller.KotlinOptionsCaller').item(mapper, server().url, rgb.newInstance(7), 'plain text',
                    [rgb.newInstance(8)])
        }

        then:
        item.color() == rgb.newInstance(7)
        item.colors() == [rgb.newInstance(8)]
        item.blob() == 'plain text'
        server().variable('color') == 'rgb(7)'
        server().variable('blob') == 'plain text'
    }

    def "a Groovy caller writes and reads a codec class and an Object scalar against an embedded server"() {
        given:
        def loader = compilation().isolated()
        def rgb = loader.loadClass('com.example.codec.Rgb')
        def inputValue = loader.loadClass('io.micronaut.graphql.tools.client.InputValue')
        def item = loader.loadClass('com.example.options.model.Item')
        def variables = loader.loadClass('com.example.options.model.ItemVariables')
        def request = item.getConstructor(variables).newInstance(variables.constructors[0].newInstance(rgb.newInstance(42), inputValue.of(12.5G),
                inputValue.omitted()))

        when:
        def response = withMapper(loader) { mapper -> request.decodeResponse(mapper, post(request.encodeRequest(mapper))).dataOrThrow() }

        then: 'a number is read as a number, an omitted list is left out'
        response.color() == rgb.newInstance(42)
        response.blob() == 12.5G
        response.colors() == null
        server().variable('color') == 'rgb(42)'
        server().variable('colors') == null
    }

    def "a date-time form reads a local date-time, an offset date-time and an instant, and normalises them to the mapped class"() {
        given:
        def loader = compilation().isolated()
        def moments = loader.loadClass('com.example.options.model.Moments').newInstance()

        when:
        def times = withMapper(loader) { mapper ->
            moments.decodeResponse(mapper, '{"data":{"times":{"stamp":"' + stamp + '","local":"' + stamp + '","moment":"' + stamp + '","zoned":"' + stamp + '"}}}').dataOrThrow()
        }

        then:
        times.stamp().toString() == offset
        times.local().toString() == local
        times.moment().toString() == instant
        times.zoned().toString().startsWith(zoned)

        where:
        stamp                       | offset                      | local               | instant                | zoned
        '2020-01-02T03:04:05'       | '2020-01-02T03:04:05Z'      | '2020-01-02T03:04:05' | '2020-01-02T03:04:05Z' | '2020-01-02T03:04:05Z'
        '2020-01-02T03:04:05+02:00' | '2020-01-02T03:04:05+02:00' | '2020-01-02T01:04:05' | '2020-01-02T01:04:05Z' | '2020-01-02T03:04:05+02:00'
        '2020-01-02T01:04:05Z'      | '2020-01-02T01:04:05Z'      | '2020-01-02T01:04:05' | '2020-01-02T01:04:05Z' | '2020-01-02T01:04:05Z'
    }

    def "a date-time of no form fails with a message that names the class and the text, and writing stays strict"() {
        given:
        def loader = compilation().isolated()
        def moments = loader.loadClass('com.example.options.model.Moments').newInstance()

        when:
        withMapper(loader) { mapper ->
            moments.decodeResponse(mapper, '{"data":{"times":{"stamp":"yesterday","local":"2020-01-02T03:04:05","moment":"2020-01-02T03:04:05","zoned":"2020-01-02T03:04:05"}}}').dataOrThrow()
        }

        then:
        def e = thrown(Exception)
        def message = messages(e)
        message.contains('java.time.OffsetDateTime') && message.contains('yesterday')

        and:
        compilation().classes.resolve('com/example/options/model/StampWire.class').toFile().exists()
    }

    private static String messages(Throwable e) {
        def found = []
        for (Throwable t = e; t != null; t = t.cause) {
            found << t.message
        }
        found.join(' / ')
    }

    private static GenerationResult run(Map<String, String> mappings, UnmappedScalars unmapped, Map<String, String> codecs, Map<String, String> forms,
                                        Collection<Path> dependencies = []) {
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withSchemaDirectory(FIXTURE).withDependencies(dependencies)
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example.options').typeMappings(mappings).unmappedScalars(unmapped)
                        .scalarCodecs(codecs).scalarWireForms(forms).build())
                .build().generate()
    }

    private ClientCompilation.Result compilation() {
        if (compiled == null) {
            def result = run(MAPPINGS, UnmappedScalars.OBJECT, CODECS, FORMS)
            assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
            def extra = ['com/example/caller/OptionsCaller.java': resource('OptionsCaller.java'), 'com/example/codec/Rgb.java': resource('Rgb.java'),
                         'com/example/codec/RgbCodec.java': resource('RgbCodec.java'),
                         'com/example/codec/WallClockCodec.java': resource('WallClockCodec.java')]
            compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-scalar-options'), result.files(), extra, FIXTURE)
            assert compiled.success, compiled.toString()
        }
        compiled
    }

    private SyntheticServer server() {
        if (holder.server == null) {
            holder.server = new SyntheticServer()
        }
        holder.server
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
        ClientScalarOptionsSpec.getResourceAsStream("/client-scalar-option-callers/${name}").text
    }

    static class ServerHolder {
        SyntheticServer server
    }

    /** A server that answers the operation Item with the variables that it received. */
    static class SyntheticServer implements Closeable {

        private final HttpServer http = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        volatile Map lastVariables = [:]

        SyntheticServer() {
            http.createContext('/graphql') { exchange ->
                def mapper = ObjectMapper.getDefault()
                lastVariables = mapper.readValue(exchange.requestBody.getText('UTF-8'), Argument.of(Map, String, Object)).variables as Map
                byte[] out = mapper.writeValueAsString([data: [item: [blob: lastVariables.blob, color: lastVariables.color, colors: lastVariables.colors]]])
                        .getBytes('UTF-8')
                exchange.responseHeaders.add('Content-Type', 'application/json')
                exchange.sendResponseHeaders(200, out.length)
                exchange.responseBody.withCloseable { it.write(out) }
            }
            http.start()
        }

        String getUrl() {
            "http://127.0.0.1:${http.address.port}/graphql"
        }

        Object variable(String name) {
            lastVariables[name]
        }

        @Override
        void close() {
            http.stop(0)
        }
    }
}

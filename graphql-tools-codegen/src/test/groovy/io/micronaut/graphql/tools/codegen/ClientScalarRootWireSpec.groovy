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

import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant

class ClientScalarRootWireSpec extends Specification {

    static final Path FIXTURE = Paths.get(ClientScalarRootWireSpec.getResource('/schema/client-scalar-roots').toURI())
    static final Instant MOMENT = Instant.ofEpochSecond(1_234_567_890L)
    static final List<Instant> MOMENTS = [MOMENT, MOMENT.plusSeconds(1)]

    @TempDir
    @Shared
    Path dir

    @Shared
    ClientCompilation.Result compiled

    def setupSpec() {
        def generated = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withSchemaDirectory(FIXTURE)
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example.roots')
                        .typeMappings([Moment: 'java.time.Instant', MomentMillis: 'java.time.Instant'])
                        .scalarWireForms([Moment: 'EPOCH_SECONDS', MomentMillis: 'EPOCH_MILLIS']).build())
                .build().generate()
        assert generated.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        def extra = [
            'com/example/roots/model/MomentValue.java': '''
package com.example.roots.model;

import io.micronaut.serde.annotation.Serdeable;
import java.time.Instant;

@Serdeable
public record MomentValue(
    @Serdeable.Serializable(using = MomentWire.class)
    @Serdeable.Deserializable(using = MomentWire.class)
    Instant value
) {
}
''',
            'com/example/roots/model/MomentsValue.java': '''
package com.example.roots.model;

import io.micronaut.serde.annotation.Serdeable;
import java.time.Instant;
import java.util.List;

@Serdeable
public record MomentsValue(
    @Serdeable.Serializable(using = MomentWire.class)
    @Serdeable.Deserializable(using = MomentWire.class)
    List<Instant> value
) {
}
''',
            'com/example/roots/model/MomentMillisValue.java': '''
package com.example.roots.model;

import io.micronaut.serde.annotation.Serdeable;
import java.time.Instant;

@Serdeable
public record MomentMillisValue(
    @Serdeable.Serializable(using = MomentMillisWire.class)
    @Serdeable.Deserializable(using = MomentMillisWire.class)
    Instant value
) {
}
''',
            'com/example/roots/model/MomentMillisListValue.java': '''
package com.example.roots.model;

import io.micronaut.serde.annotation.Serdeable;
import java.time.Instant;
import java.util.List;

@Serdeable
public record MomentMillisListValue(
    @Serdeable.Serializable(using = MomentMillisWire.class)
    @Serdeable.Deserializable(using = MomentMillisWire.class)
    List<Instant> value
) {
}
'''
        ]
        compiled = ClientCompilation.checked(dir.resolve('client'), generated.files(), extra, FIXTURE)
        assert compiled.success, compiled.toString()
    }

    def "the #scalar #shape root payload round trips through its codec and #reader"() {
        given:
        def loader = compiled.isolated()
        def variablesType = loader.loadClass("com.example.roots.model.${operation}Variables")
        def variables = variablesType.getConstructor(value instanceof List ? List : Instant).newInstance(value)
        def request = loader.loadClass("com.example.roots.model.${operation}").getConstructor(variablesType).newInstance(variables)

        when: 'the generated request writes its variables with the selected scalar codec, then the normal readers decode a result payload'
        def response = withMapper(loader) { mapper, codec ->
            def encodedVariables = mapper.readValue(request.encodeRequest(mapper), Object).variables
            def encodedVariable = encodedVariables[variable]
            encodedVariable = encodedVariable instanceof Collection ? encodedVariable.collect { it.longValue() } : encodedVariable.longValue()
            assert encodedVariable == wireValue

            def payloadWrapperClass = loader.loadClass("com.example.roots.model.${payloadClassName}")
            def payloadVariables = payloadWrapperClass.getConstructor(value instanceof List ? List : Instant).newInstance(value)
            def encodedPayload = mapper.readValue(mapper.writeValueAsBytes(payloadVariables), Object).value
            encodedPayload = encodedPayload instanceof Collection ? encodedPayload.collect { it.longValue() } : encodedPayload.longValue()
            assert encodedPayload == wireValue

            def jsonPayload = encodedPayload instanceof List ? '[' + encodedPayload.join(',') + ']' : encodedPayload.toString()
            def body = '{"data":{"' + request.getRootField() + '":' + jsonPayload + '}}'
            if (reader == 'descriptor') {
                request.decodeResponse(mapper, body).dataOrThrow()
            } else {
                codec.decodeUnwrapped(body.getBytes('UTF-8'), request.getResultType()).dataOrThrow()
            }
        }

        then:
        response == value

        where:
        scalar         | shape    | operation            | variable | payloadClassName        | value   | wireValue                       | reader
        'Moment'       | 'scalar' | 'MomentRoot'          | 'value'  | 'MomentValue'         | MOMENT  | 1234567890L                     | 'descriptor'
        'Moment'       | 'scalar' | 'MomentRoot'          | 'value'  | 'MomentValue'         | MOMENT  | 1234567890L                     | 'GraphQLCodec'
        'Moment'       | 'list'   | 'MomentListRoot'      | 'values' | 'MomentsValue'        | MOMENTS | [1234567890L, 1234567891L]      | 'descriptor'
        'Moment'       | 'list'   | 'MomentListRoot'      | 'values' | 'MomentsValue'        | MOMENTS | [1234567890L, 1234567891L]      | 'GraphQLCodec'
        'MomentMillis' | 'scalar' | 'MomentMillisRoot'    | 'value'  | 'MomentMillisValue'   | MOMENT  | 1234567890000L                  | 'descriptor'
        'MomentMillis' | 'scalar' | 'MomentMillisRoot'    | 'value'  | 'MomentMillisValue'   | MOMENT  | 1234567890000L                  | 'GraphQLCodec'
        'MomentMillis' | 'list'   | 'MomentMillisListRoot' | 'values' | 'MomentMillisListValue' | MOMENTS | [1234567890000L, 1234567891000L] | 'descriptor'
        'MomentMillis' | 'list'   | 'MomentMillisListRoot' | 'values' | 'MomentMillisListValue' | MOMENTS | [1234567890000L, 1234567891000L] | 'GraphQLCodec'
    }

    private static <T> T withMapper(ClassLoader loader, Closure<T> action) {
        def contextLoader = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def context = loader.loadClass('io.micronaut.context.ApplicationContext').builder().classLoader(loader).start()
        try {
            action.call(context.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper')),
                    context.getBean(loader.loadClass('io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec')))
        } finally {
            context.close()
            Thread.currentThread().contextClassLoader = contextLoader
        }
    }
}

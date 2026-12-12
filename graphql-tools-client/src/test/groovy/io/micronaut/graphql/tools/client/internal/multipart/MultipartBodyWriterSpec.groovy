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
package io.micronaut.graphql.tools.client.internal.multipart

import io.micronaut.core.type.Argument
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.multipart.MultipartBody
import spock.lang.Specification

import java.nio.charset.StandardCharsets

class MultipartBodyWriterSpec extends Specification {

    def 'the writer frames each part as RFC 7578 and puts the boundary in the content type'() {
        given:
        def body = MultipartBody.builder()
                .addPart('operations', '{"query":"q"}')
                .addPart('map', '{"0":["variables.file"]}')
                .addPart('0', 'a.txt', MediaType.TEXT_PLAIN_TYPE, 'hello'.getBytes(StandardCharsets.UTF_8))
                .build()
        def request = HttpRequest.POST('/graphql', '').contentType(MediaType.MULTIPART_FORM_DATA_TYPE)
        def out = new ByteArrayOutputStream()

        when:
        new MultipartBodyWriter().writeTo(Argument.of(MultipartBody), MediaType.MULTIPART_FORM_DATA_TYPE, body, request.headers, out)

        then:
        def contentType = request.headers.get('Content-Type')
        contentType.startsWith('multipart/form-data; boundary=')
        def boundary = contentType.substring('multipart/form-data; boundary='.length())
        out.toString(StandardCharsets.UTF_8.name()) == ([
                "--${boundary}",
                'Content-Disposition: form-data; name="operations"',
                '',
                '{"query":"q"}',
                "--${boundary}",
                'Content-Disposition: form-data; name="map"',
                '',
                '{"0":["variables.file"]}',
                "--${boundary}",
                'Content-Disposition: form-data; name="0"; filename="a.txt"',
                'Content-Type: text/plain',
                '',
                'hello',
                "--${boundary}--",
                ''
        ].join('\r\n'))
    }
}

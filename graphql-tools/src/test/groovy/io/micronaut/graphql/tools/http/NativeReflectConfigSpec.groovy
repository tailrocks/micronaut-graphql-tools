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
package io.micronaut.graphql.tools.http

import groovy.json.JsonSlurper
import spock.lang.Specification

/**
 * The jar registers the request body of the HTTP controller for reflection. Jackson 3 databind reads the bean by reflection, and in a
 * native image a JSON POST is answered with 400 when the type is not registered; the native run of the example suites proves it, and this
 * spec keeps the entry in the jar and in step with the class.
 */
class NativeReflectConfigSpec extends Specification {

    static final String RESOURCE = 'META-INF/native-image/io.micronaut.graphql.tools/micronaut-graphql-tools/reflect-config.json'
    static final String BODY = 'io.micronaut.graphql.tools.internal.http.LibraryGraphQLRequestBody'

    def "the jar registers the request body bean, and every entry names a class of the library"() {
        given:
        def stream = getClass().classLoader.getResourceAsStream(RESOURCE)

        expect:
        stream != null
        def entries = new JsonSlurper().parse(stream) as List<Map>
        def body = entries.find { it.name == BODY }
        body != null
        body.allDeclaredFields == true
        body.allPublicMethods == true
        body.allDeclaredConstructors == true
        entries.every { Class.forName(it.name as String, false, getClass().classLoader) != null }
    }
}

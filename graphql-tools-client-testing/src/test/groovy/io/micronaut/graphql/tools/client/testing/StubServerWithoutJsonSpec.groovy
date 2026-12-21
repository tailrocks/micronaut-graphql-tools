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

import spock.lang.Specification

/** A class path with no JSON implementation: the server says what to add, and a mapper given to the builder is the way out. */
class StubServerWithoutJsonSpec extends Specification {

    private static final String IMPLEMENTATIONS = /serde-support|serde-jackson|jackson-|micronaut-jackson/

    /** Runs the body with a class loader that sees the class path of this test without any JSON implementation. */
    private static Object withoutJsonImplementation(Closure body) {
        def kept = System.getProperty('java.class.path').split(File.pathSeparator).findAll { !(it =~ IMPLEMENTATIONS) }
        def loader = new URLClassLoader(kept.collect { new File(it).toURI().toURL() } as URL[], ClassLoader.platformClassLoader)
        def saved = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        try {
            body(loader)
        } finally {
            Thread.currentThread().contextClassLoader = saved
            loader.close()
        }
    }

    void "start fails with a message that names what to add when no JSON implementation is on the class path"() {
        when:
        withoutJsonImplementation { loader ->
            loader.loadClass('io.micronaut.graphql.tools.client.testing.GraphQLStubServer').getMethod('start', String).invoke(null, '/graphql')
        }

        then:
        def failure = thrown(java.lang.reflect.InvocationTargetException)
        failure.cause instanceof IllegalStateException
        failure.cause.message.contains('JsonMapper')
        failure.cause.message.contains('micronaut-serde-jackson')
    }

    void "a variables matcher fails the same way, because it parses the expected JSON"() {
        when:
        withoutJsonImplementation { loader ->
            loader.loadClass('io.micronaut.graphql.tools.client.testing.RequestMatcher').getMethod('variables', String).invoke(null, '{}')
        }

        then:
        def failure = thrown(java.lang.reflect.InvocationTargetException)
        failure.cause instanceof IllegalStateException
        failure.cause.message.contains('micronaut-serde-jackson')
    }
}

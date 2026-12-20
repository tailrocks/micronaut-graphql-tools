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
package io.micronaut.graphql.tools.client.internal

import io.micronaut.context.ApplicationContext
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.tools.client.internal.GeneratorVersionGuard.Compatibility
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration.VersionCheck
import spock.lang.Specification
import spock.lang.TempDir

import java.net.URL
import java.nio.file.Files
import java.nio.file.Path

class GeneratorVersionGuardSpec extends Specification {

    @TempDir Path dir

    def "#generator against #runtime is #expected"() {
        expect:
        GeneratorVersionGuard.compare(generator, runtime) == expected

        where:
        generator    | runtime      || expected
        '1.2.3'      | '1.2.3'      || Compatibility.MATCH
        '1.2.3'      | '1.2.9'      || Compatibility.PATCH_DIFFERENT
        '1.2.3'      | '1.3.0'      || Compatibility.LINE_DIFFERENT
        '1.2.3'      | '2.2.3'      || Compatibility.LINE_DIFFERENT
        '1.0.0-M4'   | '1.0.0-M4'   || Compatibility.MATCH
        '1.0.0-M4'   | '1.0.0-M5'   || Compatibility.LINE_DIFFERENT
        '1.0.0-M5'   | '1.0.0'      || Compatibility.LINE_DIFFERENT
        '1.0.1-M5'   | '1.0.2-M5'   || Compatibility.PATCH_DIFFERENT
        'unknown'    | '1.0.0'      || Compatibility.LINE_DIFFERENT
    }

    def "a stamp with the client version matches, with another patch it is accepted in every mode"() {
        given:
        def loader = loader('1.2.9', stamps)

        when:
        def guard = new GeneratorVersionGuard(mode, loader)

        then:
        guard.findings*.compatibility() == [expected]

        where:
        mode              | stamps   || expected
        VersionCheck.FAIL | ['1.2.9'] || Compatibility.MATCH
        VersionCheck.FAIL | ['1.2.1'] || Compatibility.PATCH_DIFFERENT
        VersionCheck.WARN | ['1.2.1'] || Compatibility.PATCH_DIFFERENT
    }

    def "another minor version is found in WARN, fails the startup in FAIL and is not read in OFF"() {
        given:
        def loader = loader('1.2.9', ['1.1.0'])

        when:
        def warned = new GeneratorVersionGuard(VersionCheck.WARN, loader)
        def off = new GeneratorVersionGuard(VersionCheck.OFF, loader)
        new GeneratorVersionGuard(VersionCheck.FAIL, loader)

        then:
        warned.findings*.compatibility() == [Compatibility.LINE_DIFFERENT]
        warned.findings[0].generator() == '1.1.0'
        warned.findings[0].runtime() == '1.2.9'
        off.findings.empty
        def e = thrown(ConfigurationException)
        e.message.contains('1.1.0')
        e.message.contains('1.2.9')
        e.message.contains('micronaut.graphql.tools.client.version-check')
    }

    def "without a stamp, as in hand-written code, nothing is checked"() {
        expect:
        new GeneratorVersionGuard(VersionCheck.FAIL, loader('1.2.9', [])).findings.empty
    }

    def "every stamp on the class path is checked"() {
        when:
        def guard = new GeneratorVersionGuard(VersionCheck.WARN, loader('1.2.9', ['1.2.1', '1.0.0']))

        then:
        guard.findings*.compatibility() == [Compatibility.PATCH_DIFFERENT, Compatibility.LINE_DIFFERENT]
    }

    def "a stamp that is not a valid properties file fails and names the stamp"() {
        given:
        def runtimeRoot = dir.resolve(UUID.randomUUID().toString())
        write(runtimeRoot.resolve(GeneratorVersionGuard.RUNTIME), '1.2.9')
        def stampRoot = dir.resolve(UUID.randomUUID().toString())
        Files.createDirectories(stampRoot.resolve(GeneratorVersionGuard.STAMP).parent)
        Files.writeString(stampRoot.resolve(GeneratorVersionGuard.STAMP), 'version=1.2.9\nbroken=\\uZZZZ\n')
        def loader = new URLClassLoader([runtimeRoot.toUri().toURL(), stampRoot.toUri().toURL()] as URL[], (ClassLoader) null)

        when:
        new GeneratorVersionGuard(VersionCheck.WARN, loader)

        then:
        def failure = thrown(IllegalStateException)
        failure.message.contains(stampRoot.toString())
        failure.message.contains(GeneratorVersionGuard.STAMP)
        failure.cause instanceof IllegalArgumentException
    }

    def "the default is WARN and the key sets the mode"() {
        expect:
        new GraphQLClientConfiguration().versionCheck == VersionCheck.WARN
        ApplicationContext.run(['micronaut.graphql.tools.client.version-check': 'FAIL']).withCloseable {
            it.getBean(GraphQLClientConfiguration).versionCheck == VersionCheck.FAIL
        }
        ApplicationContext.run(['micronaut.graphql.tools.client.version-check': 'off']).withCloseable {
            it.getBean(GraphQLClientConfiguration).versionCheck == VersionCheck.OFF
        }
    }

    def "the client build writes its version, and the application context starts the guard"() {
        expect:
        GeneratorVersionGuard.getClassLoader().getResource(GeneratorVersionGuard.RUNTIME) != null
        ApplicationContext.run().withCloseable {
            it.getBean(GeneratorVersionGuard).findings.empty
        }
    }

    def "the application context class loader supplies generator stamps"() {
        given:
        Path stampRoot = dir.resolve(UUID.randomUUID().toString())
        Path stamp = stampRoot.resolve(GeneratorVersionGuard.STAMP)
        Path runtime = stampRoot.resolve(GeneratorVersionGuard.RUNTIME)
        write(stamp, 'context-only')
        write(runtime, 'context-only')
        URL stampUrl = stamp.toUri().toURL()
        URL runtimeUrl = runtime.toUri().toURL()
        def loader = new ClassLoader(GeneratorVersionGuard.class.classLoader) {
            @Override
            URL getResource(String name) {
                name == GeneratorVersionGuard.RUNTIME ? runtimeUrl : super.getResource(name)
            }

            @Override
            Enumeration<URL> getResources(String name) {
                name == GeneratorVersionGuard.STAMP ? Collections.enumeration([stampUrl]) : super.getResources(name)
            }
        }

        when:
        ApplicationContext.builder()
                .classLoader(loader)
                .properties(['micronaut.graphql.tools.client.version-check': 'FAIL'])
                .start()

        then:
        def e = thrown(Exception)
        e.message.contains('context-only')
    }

    private ClassLoader loader(String runtime, List<String> stamps) {
        Path root = dir.resolve(UUID.randomUUID().toString())
        write(root.resolve(GeneratorVersionGuard.RUNTIME), runtime)
        List<URL> urls = [root.toUri().toURL()]
        stamps.eachWithIndex { version, i ->
            Path stampRoot = dir.resolve(UUID.randomUUID().toString())
            write(stampRoot.resolve(GeneratorVersionGuard.STAMP), version)
            urls << stampRoot.toUri().toURL()
        }
        new URLClassLoader(urls as URL[], (ClassLoader) null)
    }

    private static void write(Path file, String version) {
        Files.createDirectories(file.parent)
        Files.writeString(file, "version=${version}\n")
    }
}

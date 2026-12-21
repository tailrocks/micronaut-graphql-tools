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

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** The generated packages that the stamps on the class path name, as the generator writes them. */
class GeneratedPackagesSpec extends Specification {

    @TempDir Path dir

    def "a stamp of the generator names its packages"() {
        expect:
        GeneratedPackages.read(loader(['# The version of the generator that wrote the code of this module.\nversion=2.0.0\npackages=a.model,a.names\n'])) ==
                ['a.model', 'a.names']
    }

    def "the stamps of several modules are merged into one sorted list without repeats"() {
        expect:
        GeneratedPackages.read(loader(['version=2.0.0\npackages=b.model,a.model\n', 'version=2.0.0\npackages=c.model,a.model\n'])) ==
                ['a.model', 'b.model', 'c.model']
    }

    def "a stamp of an older generator has no packages, and no stamp has none either"() {
        expect:
        GeneratedPackages.read(loader(['version=1.0.0\n'])) == []
        GeneratedPackages.read(loader(['version=1.0.0\n', 'version=2.0.0\npackages=a.model\n'])) == ['a.model']
        GeneratedPackages.read(loader([])) == []
    }

    def "blanks around a name and empty entries are ignored"() {
        expect:
        GeneratedPackages.read(loader(['packages= a.model , ,b.model,\n'])) == ['a.model', 'b.model']
        GeneratedPackages.read(loader(['packages=\n'])) == []
    }

    def "a package with a non-ASCII letter survives, as the generator writes the stamp in UTF-8"() {
        given:
        def stamp = 'version=2.0.0\npackages=a.model,caf\u00e9.mod\u00e8le\n'

        expect:
        GeneratedPackages.read(loader([stamp])) == ['a.model', 'caf\u00e9.mod\u00e8le']
    }

    def "a name that is no package fails and names the stamp"() {
        given:
        def loader = loader(['version=2.0.0\npackages=a.model,not a package\n'])

        when:
        GeneratedPackages.read(loader)

        then:
        def failure = thrown(IllegalStateException)
        failure.message.contains("'not a package'")
        failure.message.contains(GeneratorVersionGuard.STAMP)
    }

    def "a stamp that is not a valid properties file fails and names the stamp"() {
        given:
        def loader = loader(['version=2.0.0\npackages=a.model\nbroken=\\uZZZZ\n'])

        when:
        GeneratedPackages.read(loader)

        then:
        def failure = thrown(IllegalStateException)
        failure.message.contains(GeneratorVersionGuard.STAMP)
        failure.cause instanceof IllegalArgumentException
    }

    /** A class loader that sees one stamp for each of the contents, as the jars of several modules would show them. */
    private ClassLoader loader(List<String> stamps) {
        List<URL> roots = stamps.collect { content ->
            Path root = dir.resolve(UUID.randomUUID().toString())
            Path file = root.resolve(GeneratorVersionGuard.STAMP)
            Files.createDirectories(file.parent)
            Files.writeString(file, content, StandardCharsets.UTF_8)
            root.toUri().toURL()
        }
        new URLClassLoader(roots as URL[], (ClassLoader) null)
    }
}

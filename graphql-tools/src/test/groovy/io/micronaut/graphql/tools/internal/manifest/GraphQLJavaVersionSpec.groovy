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
package io.micronaut.graphql.tools.internal.manifest

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

/**
 * The reader of the graphql-java version for the startup check (#1796), on small jars that have the manifest shapes of the real
 * graphql-java jars, and on the real jar of the test classpath. The jars of 20.2 to 25.0 carry {@code Bundle-SymbolicName},
 * {@code Bundle-Version} and {@code Automatic-Module-Name}; the jars of 26.x carry only {@code Manifest-Version} and
 * {@code Automatic-Module-Name: com.graphqljava}. The reader takes only the URL of the class and has no class loader to scan; the
 * decoy jar of an older graphql-java around a read documents that, but the guarantee is the signature of the reader, not the decoy.
 */
class GraphQLJavaVersionSpec extends Specification {

    static final String GRAPHQL_CLASS = 'graphql/GraphQL.class'
    static final String MODULE = 'com.graphqljava'

    @TempDir
    Path directory

    /** A jar with one class entry and, when {@code attributes} is not null, a manifest with these main attributes. */
    private Path jar(String name, Map<String, String> attributes, Path parent = directory) {
        Files.createDirectories(parent)
        Path file = parent.resolve(name)
        Manifest manifest = null
        if (attributes != null) {
            manifest = new Manifest()
            manifest.mainAttributes.put(Attributes.Name.MANIFEST_VERSION, '1.0')
            attributes.each { key, value -> manifest.mainAttributes.putValue(key, value) }
        }
        def out = manifest == null ? new JarOutputStream(Files.newOutputStream(file)) : new JarOutputStream(Files.newOutputStream(file), manifest)
        out.withCloseable {
            it.putNextEntry(new JarEntry(GRAPHQL_CLASS))
            it.write(1)
            it.closeEntry()
        }
        return file
    }

    /** The manifest of a graphql-java jar of 20.2 to 25.0. */
    private static Map<String, String> bundle(String version) {
        return ['Bundle-SymbolicName': 'graphql-java', 'Bundle-Version': version, 'Automatic-Module-Name': MODULE]
    }

    /** The manifest of a graphql-java 26.x jar: Manifest-Version and the module name, no Bundle-* header. */
    private static Map<String, String> modular() {
        return ['Automatic-Module-Name': MODULE]
    }

    private static URL classOf(Path jar) {
        return URI.create('jar:' + jar.toUri() + '!/' + GRAPHQL_CLASS).toURL()
    }

    /** An older graphql-java, 21.3, that a scan of the class path would find; it is on a class loader that is alive during the read. */
    private String withDecoy(Closure<String> read) {
        def decoy = jar('decoy.jar', bundle('21.3.0'), directory.resolve('decoy'))
        new URLClassLoader([decoy.toUri().toURL()] as URL[], null).withCloseable { read() }
    }

    private String read(Path jar) {
        return withDecoy { GraphQLJavaVersion.ofJarOf(classOf(jar)) }
    }

    void "a jar of the 26.x shape, only the module name, is graphql-java without a version: unknown, with a decoy 21.3 around"() {
        expect:
        read(jar('own.jar', modular())) == 'unknown'
    }

    void "a jar of the 20.2 to 25.0 shape says its version: #bundle is #expected"() {
        expect:
        read(jar('own.jar', bundle(bundle))) == expected

        where:
        bundle   | expected
        '25.0.0' | '25.0'
        '25.0'   | '25.0'
        '24.0.1' | '24.0.1'
        '23.1.0' | '23.1'
        '20.2.0' | '20.2'
    }

    void "either header identifies the jar, and the version is its Bundle-Version or unknown: #attributes"() {
        expect:
        read(jar('own.jar', attributes)) == expected

        where:
        attributes                                                                  | expected
        ['Bundle-SymbolicName': 'graphql-java', 'Bundle-Version': '24.3.0']         | '24.3'
        ['Automatic-Module-Name': MODULE, 'Bundle-Version': '24.3.0']               | '24.3'
        ['Bundle-SymbolicName': 'graphql-java']                                     | 'unknown'
        ['Bundle-SymbolicName': 'graphql-java', 'Bundle-Version': '']               | 'unknown'
        ['Bundle-SymbolicName': 'graphql-java', 'Bundle-Version': '  ']             | 'unknown'
    }

    void "a jar whose manifest is the application's, a fat jar, is unknown, and so is a version that it carries for another jar: #attributes"() {
        expect:
        read(jar('own.jar', attributes)) == 'unknown'

        where:
        attributes << [
                ['Implementation-Title': 'application'],
                ['Main-Class': 'example.Application', 'Automatic-Module-Name': 'example.app'],
                ['Bundle-SymbolicName': 'application', 'Bundle-Version': '9.9.0'],
                [:],
        ]
    }

    void "a jar without a manifest is unknown"() {
        expect:
        read(jar('own.jar', null)) == 'unknown'
    }

    void "a jar whose manifest cannot be read is unknown"() {
        given:
        Path broken = directory.resolve('broken.jar')
        Files.writeString(broken, 'not a jar')
        Path garbage = directory.resolve('garbage.jar')
        new JarOutputStream(Files.newOutputStream(garbage)).withCloseable {
            it.putNextEntry(new JarEntry('META-INF/MANIFEST.MF'))
            it.write('this is not a header\n'.bytes)
            it.closeEntry()
        }

        expect:
        read(broken) == 'unknown'
        read(garbage) == 'unknown'
    }

    void "a class that is not in a jar, exploded classes, or that the class loader does not have is unknown"() {
        given:
        Path classes = directory.resolve('classes')
        Files.createDirectories(classes.resolve('graphql'))
        Path type = Files.write(classes.resolve(GRAPHQL_CLASS), [1] as byte[])

        expect:
        GraphQLJavaVersion.ofJarOf(type.toUri().toURL()) == 'unknown'
        GraphQLJavaVersion.ofJarOf(null) == 'unknown'
    }

    void "a nested jar URL is cut at its last separator, and the handler of the JDK, which cannot open a jar in a jar, gives unknown"() {
        given:
        Path outer = jar('outer.jar', bundle('23.1.0'))
        URL nested = URI.create('jar:' + outer.toUri() + '!/lib/graphql-java.jar!/' + GRAPHQL_CLASS).toURL()

        expect:
        GraphQLJavaVersion.ofJarOf(nested) == 'unknown'
    }

    void "the real graphql-java jar of this leg is read as the leg says, so that a change of the jar shape is caught"() {
        given:
        String leg = System.getProperty('graphql.java.leg')
        String floor = System.getProperty('graphql.java.floor')

        expect:
        leg != null && floor != null
        def version = GraphQLJavaVersion.ofOwnJar()
        switch (leg) {
            case 'floor':
                // 23.1 carries Bundle-Version, and the binding manifest scan reads the same version
                assert version == floor
                assert GraphQLJavaVersion.get() == floor
                break
            case 'default':
            case 'ceiling':
                // 26.0 and 26.2 carry no Bundle-Version: the check cannot read them and does nothing
                assert version == 'unknown'
                break
            default:
                // latest: the canary, whatever the newest release carries
                assert version ==~ /unknown|\d+\.\d+(\.\d+)?.*/
        }
    }

}

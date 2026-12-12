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

import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import javax.tools.ToolProvider

/**
 * The option modelInterfaces where it meets the schema and the class path: an interface that the schema already implies is listed once,
 * a nested interface written in binary form is written in source form, an interface of a dependency jar is checked against that jar,
 * and an empty list gives the output of the option left out.
 */
class ModelInterfacesSpec extends Specification {

    // Entry is a union of which Pet is a member; a union is a plain interface without methods under NEVER, so PetFilter can implement it too
    static final String SCHEMA = 'union Entry = Pet\ntype Pet { id: ID! name: String }\ninput PetFilter { name: String }\n'

    @TempDir Path dir

    // Pet implements Node, and Node has a field, so only Pet is a model that implements it: the input type is not in this schema
    static final String IMPLIED_SCHEMA = 'interface Node { id: ID! }\ntype Pet implements Node { id: ID! name: String }\n'

    private GenerationResult generate(Options options, ClassLoader classes = ClassLoader.platformClassLoader, String schema = SCHEMA) {
        Path file = Files.createDirectories(dir.resolve('schema')).resolve('schema.graphqls')
        Files.writeString(file, schema)
        GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out'))
                .withModelInterfaceClasses(classes).withOptions(options).build().generate()
    }

    private static Options.Builder base(Language language) {
        Options.builder().packageName('com.example').language(language)
    }

    private static String file(GenerationResult result, String simpleName) {
        result.files().find { it.path().endsWith("/${simpleName}.java") || it.path().endsWith("/${simpleName}.kt")
                || it.path().endsWith("/${simpleName}.groovy") }.content()
    }

    /**
     * The header of the generated Pet type, from its name to the brace that opens its body, or to the end of a type without a body: the
     * interfaces it implements are there.
     */
    private static String header(GenerationResult result) {
        String source = file(result, 'Pet')
        int start = source.indexOf('Pet')
        int end = source.indexOf('{', start)
        source.substring(start, end < 0 ? source.length() : end)
    }

    /** The qualified name of a generated type, read from the path the generator gives its file. */
    private static String qualifiedName(GenerationResult result, String simpleName) {
        result.files().find { it.path() ==~ /.*\/${simpleName}\.(java|kt|groovy)/ }
                .path().replaceFirst(/\.(java|kt|groovy)$/, '').replace('/', '.')
    }

    /** The number of whole-word occurrences of the word in the text. */
    private static int occurrences(String text, String word) {
        def matcher = java.util.regex.Pattern.compile('\\b' + java.util.regex.Pattern.quote(word) + '\\b').matcher(text)
        int count = 0
        while (matcher.find()) {
            count++
        }
        count
    }

    /** Compiles the sources of the language; the resources of the generator are not sources. */
    private void assertCompiles(Language language, List<GeneratedFile> generated, List<Path> classpath, String name) {
        String extension = language == Language.JAVA ? '.java' : language == Language.KOTLIN ? '.kt' : '.groovy'
        List<GeneratedFile> files = generated.findAll { it.path().endsWith(extension) }
        if (language == Language.JAVA) {
            Path classes = Files.createDirectories(dir.resolve("${name}-classes"))
            Path sources = Files.createDirectories(dir.resolve("${name}-sources"))
            List<String> paths = files.collect { file ->
                Path path = sources.resolve(file.path())
                Files.createDirectories(path.parent)
                Files.writeString(path, file.content())
                path.toString()
            }
            ByteArrayOutputStream errors = new ByteArrayOutputStream()
            String path = ([System.getProperty('java.class.path')] + classpath*.toString()).join(File.pathSeparator)
            int status = ToolProvider.systemJavaCompiler.run(null, null, errors, '-d', classes.toString(), '-cp', path, *paths)
            assert status == 0 : errors.toString()
        } else if (language == Language.KOTLIN) {
            def sources = files.collectEntries { [(it.path()): it.content()] }
            def result = KotlinCompilation.compile(Files.createDirectories(dir.resolve("${name}-kotlin")), sources,
                    classpath.isEmpty() ? Files.createDirectories(dir.resolve("${name}-none")) : classpath.first())
            assert result.success : result.output
        } else {
            new GroovyInMemoryCompiler().assertCompiles(files)
        }
    }

    @Unroll
    def "an interface that the schema implies is listed once in the #language model, before the listed ones"() {
        given:
        def node = qualifiedName(generate(base(language).build(), ClassLoader.platformClassLoader, IMPLIED_SCHEMA), 'Node')
        def result = generate(base(language).modelInterfaces(['java.io.Serializable', node]).build(), ClassLoader.platformClassLoader,
                IMPLIED_SCHEMA)
        def implementing = header(result)

        expect:
        !result.hasErrors()
        occurrences(implementing, 'Node') == 1
        implementing.indexOf('Node') < implementing.indexOf('Serializable')
        assertCompiles(language, result.files(), [], "implied-${language}")

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    @Unroll
    def "a nested interface written in binary form is written in source form and compiles, in #language"() {
        given:
        Path classes = Files.createDirectories(dir.resolve('nested-classes'))
        Path source = Files.createDirectories(dir.resolve('nested-src/example')).resolve('Outer.java')
        Files.writeString(source, 'package example; public interface Outer { interface Inner {} }')
        assert ToolProvider.systemJavaCompiler.run(null, null, null, '-d', classes.toString(), source.toString()) == 0
        def loader = new URLClassLoader([classes.toUri().toURL()] as URL[], ClassLoader.platformClassLoader)

        when:
        def result = generate(base(language).modelInterfaces(['example.Outer$Inner']).build(), loader)
        def implementing = header(result)

        then:
        !result.hasErrors()
        implementing.contains('Outer.Inner')
        !implementing.contains('Outer$Inner')
        assertCompiles(language, result.files(), [classes], "nested-${language}")

        where:
        language << [Language.JAVA, Language.KOTLIN]
    }

    def "a nested interface listed in source form and in binary form is reported as listed more than once"() {
        given:
        Path classes = Files.createDirectories(dir.resolve('alias-classes'))
        Path source = Files.createDirectories(dir.resolve('alias-src/example')).resolve('Outer.java')
        Files.writeString(source, 'package example; public interface Outer { interface Inner {} }')
        assert ToolProvider.systemJavaCompiler.run(null, null, null, '-d', classes.toString(), source.toString()) == 0
        def loader = new URLClassLoader([classes.toUri().toURL()] as URL[], ClassLoader.platformClassLoader)

        when:
        def result = generate(base(Language.JAVA).modelInterfaces(['example.Outer$Inner', 'example.Outer.Inner']).build(), loader)

        then:
        result.diagnostics()*.message() == ["modelInterfaces: 'example.Outer.Inner' is listed more than once"]
    }

    @Unroll
    def "a modelInterfaces entry that is the name of a generated model is rejected, in #language"() {
        given:
        def pet = qualifiedName(generate(base(language).build()), 'Pet')

        when:
        def result = generate(base(language).modelInterfaces([pet]).build())

        then:
        result.diagnostics()*.message() == ["modelInterfaces: '${pet}' is the name of a generated type, so no model can implement it".toString()]
        result.files().isEmpty()

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    def "a union that a model is a member of is implemented once when the option lists it too, and listing it twice is reported"() {
        given:
        def entry = qualifiedName(generate(base(Language.JAVA).build()), 'Entry')

        when:
        def once = generate(base(Language.JAVA).modelInterfaces([entry]).build())
        def twice = generate(base(Language.JAVA).modelInterfaces([entry, entry]).build())

        then:
        !once.hasErrors()
        occurrences(header(once), 'Entry') == 1
        twice.diagnostics()*.message() == ["modelInterfaces: '${entry}' is listed more than once".toString()]
    }

    def "an interface of a dependency jar is checked against that jar: its interface is accepted and its class is rejected"() {
        given:
        def jar = io.micronaut.core.naming.Named.protectionDomain.codeSource.location
        def classes = new URLClassLoader([jar] as URL[], ClassLoader.platformClassLoader)

        when:
        def accepted = generate(base(Language.JAVA).modelInterfaces(['io.micronaut.core.naming.Named']).build(), classes)
        def rejected = generate(base(Language.JAVA).modelInterfaces(['io.micronaut.core.naming.NameUtils']).build(), classes)

        then:
        !accepted.hasErrors()
        file(accepted, 'Pet').contains('io.micronaut.core.naming.Named')
        rejected.diagnostics()*.message() == ["modelInterfaces: 'io.micronaut.core.naming.NameUtils' is a class, not an interface"]
    }

    def "a generated Java model with Serializable listed round-trips through Java serialization to an equal object"() {
        given:
        def result = generate(base(Language.JAVA).modelInterfaces(['java.io.Serializable']).build())
        assertCompiles(Language.JAVA, result.files(), [], 'serial')
        def loader = new URLClassLoader([dir.resolve('serial-classes').toUri().toURL()] as URL[], getClass().classLoader)
        def pet = loader.loadClass(qualifiedName(result, 'Pet'))
        def original = pet.declaredConstructors.first().newInstance('1', 'Rex')

        when:
        def bytes = new ByteArrayOutputStream()
        new ObjectOutputStream(bytes).withCloseable { it.writeObject(original) }
        def copy = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())) {
            @Override
            protected Class<?> resolveClass(ObjectStreamClass description) {
                Class.forName(description.name, false, loader)
            }
        }.withCloseable { it.readObject() }

        then:
        Serializable.isAssignableFrom(pet)
        !copy.is(original)
        copy == original
        copy.hashCode() == original.hashCode()
    }

    @Unroll
    def "a bean input implements the listed interfaces and compiles, in #language"() {
        given:
        def result = generate(base(language).inputStyle(InputStyle.BEAN).modelInterfaces(['java.io.Serializable']).build())
        def source = file(result, 'PetFilter')

        expect:
        !result.hasErrors()
        source =~ /PetFilter[^{]*Serializable/
        assertCompiles(language, result.files(), [], "bean-input-${language}")

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    @Unroll
    def "an empty modelInterfaces list gives the output of the option left out, in #language"() {
        given:
        def unset = generate(base(language).build())
        def empty = generate(base(language).modelInterfaces([]).build())

        expect:
        empty.files()*.path() == unset.files()*.path()
        empty.files()*.content() == unset.files()*.content()

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }
}

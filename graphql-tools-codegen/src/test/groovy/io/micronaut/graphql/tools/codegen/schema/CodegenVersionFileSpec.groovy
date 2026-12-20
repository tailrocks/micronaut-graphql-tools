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
package io.micronaut.graphql.tools.codegen.schema

import io.micronaut.graphql.tools.codegen.ClientPackageLayout
import io.micronaut.graphql.tools.codegen.ClientStyle
import io.micronaut.graphql.tools.codegen.GeneratedFile
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator
import io.micronaut.graphql.tools.codegen.Language
import io.micronaut.graphql.tools.codegen.Mode
import io.micronaut.graphql.tools.codegen.Options
import io.micronaut.graphql.tools.codegen.OperationPackages
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class CodegenVersionFileSpec extends Specification {

    @TempDir Path dir

    def "the file stamps the version of the build that produced the generator"() {
        given:
        def properties = new Properties()
        properties.load(new StringReader(CodegenVersionFile.of().content()))

        expect:
        CodegenVersionFile.PATH == 'META-INF/micronaut-graphql-tools/codegen.properties'
        CodegenVersionFile.version() == System.getProperty('codegen.version')
        properties.getProperty('version') == CodegenVersionFile.version()
        CodegenVersionFile.of('1.2.3').content() == '# The version of the generator that wrote the code of this module.\nversion=1.2.3\n'
    }

    def "every successful run writes the stamp as a resource, and an invalid run writes none"() {
        given:
        def schema = Files.writeString(dir.resolve('schema.graphqls'), 'type Query { hello: String }')

        when:
        def ok = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('p').build()).build().generate()
        def failed = GraphQLCodeGenerator.builder().withSchemaFiles(dir.resolve('missing.graphqls')).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('p').build()).build().generate()

        then:
        ok.files().find { it.path() == CodegenVersionFile.PATH }.isResource()
        ok.files().findAll { it.isResource() }*.path() == [CodegenVersionFile.PATH]
        failed.files().empty
    }

    def "the stamp lists the packages of the generated code on one sorted line, and no line when there is none"() {
        expect:
        CodegenVersionFile.PACKAGES_KEY == 'packages'
        CodegenVersionFile.of('1.2.3', ['b.model', 'a', 'b.model']).content() ==
                '# The version of the generator that wrote the code of this module.\nversion=1.2.3\npackages=a,b.model\n'
        CodegenVersionFile.of('1.2.3', []).content() == CodegenVersionFile.of('1.2.3').content()
        CodegenVersionFile.of(['x.y']).content() == CodegenVersionFile.of(CodegenVersionFile.version(), ['x.y']).content()
    }

    def "a server run in #language stamps the package of the models, and not the resolver contracts or the name constants"() {
        given:
        def schema = Files.writeString(dir.resolve('schema.graphqls'),
                'type Query { book: Book }\ntype Book { title: String shelf: Shelf }\nenum Shelf { TOP }\ninput Filter { text: String }')

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('p').language(language).build()).build().generate()

        then:
        result.files().any { it.path().startsWith('p/resolver/') }
        result.files().any { it.path().startsWith('p/names/') }
        packagesOf(result.files().find { it.path() == CodegenVersionFile.PATH }) == ['p.model']

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    def "a server run stamps the packages of the enums, inputs and models of every package they are in, and no other"() {
        given:
        def schema = Files.writeString(dir.resolve('schema.graphqls'),
                'type Query { book: Book }\ntype Book { title: String shelf: Shelf }\nenum Shelf { TOP }\ninput Filter { text: String }')

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('p').modelPackage('app.books').resolverPackage('app.api').namesPackage('app.names').build())
                .build().generate()

        then:
        packagesOf(result.files().find { it.path() == CodegenVersionFile.PATH }) == ['app.books']
    }

    def "a client run stamps the packages that hold a Serde type, which is where the models, inputs, enums, codecs and variables are"() {
        when:
        def result = GraphQLCodeGenerator.builder().withSchemaDirectory(CLIENT_FIXTURE).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').modelPackage('app.books').build()).build().generate()
        def stamped = packagesOf(result.files().find { it.path() == CodegenVersionFile.PATH })

        then:
        result.diagnostics().findAll { it.isError() }.empty
        stamped == serdePackages(result.files())
        stamped.contains('app.books')
    }

    def "a client run leaves out the package of the client interface, which holds no Serde type"() {
        when:
        def result = GraphQLCodeGenerator.builder().withSchemaDirectory(CLIENT_FIXTURE).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').modelPackage('app.books')
                        .generateInterface(true).build()).build().generate()
        def stamped = packagesOf(result.files().find { it.path() == CodegenVersionFile.PATH })

        then:
        result.files().any { it.path() == 'com/example/Client.java' }
        stamped == serdePackages(result.files())
        stamped == ['app.books']
    }

    def "a client run with the types, fragments and requests in packages of their own stamps each package that holds a Serde type"() {
        given:
        def layout = Paths.get(CodegenVersionFileSpec.getResource('/schema/client-legacy-packages').toURI())

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaDirectory(layout).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('example').clientStyle(ClientStyle.APOLLO_LEGACY)
                        .clientPackageLayout(ClientPackageLayout.SPLIT).operationPackages(OperationPackages.SOURCE).build()).build().generate()
        def stamped = packagesOf(result.files().find { it.path() == CodegenVersionFile.PATH })

        then:
        result.diagnostics().findAll { it.isError() }.empty
        stamped == serdePackages(result.files())
        stamped == ['example.model.fragment', 'example.model.ops', 'example.model.ops.mutation', 'example.model.ops.query', 'example.model.type']
    }

    def "a client run stamps the package of the scalar codec that a mapping needs"() {
        given:
        def scalars = Paths.get(CodegenVersionFileSpec.getResource('/schema/client-scalars').toURI())

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaDirectory(scalars).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example')
                        .typeMappings([Decimal: 'java.math.BigDecimal', Big: 'java.lang.Long', Moment: 'java.time.Instant']).build()).build().generate()
        def stamped = packagesOf(result.files().find { it.path() == CodegenVersionFile.PATH })

        then:
        result.diagnostics().findAll { it.isError() }.empty
        result.files().any { it.path() == 'com/example/model/BigWire.java' }
        stamped == serdePackages(result.files())
        stamped == ['com.example.model']
    }

    def "a client run stamps the package of a scalar codec that is on its own, apart from every model"() {
        given:
        def layout = Paths.get(CodegenVersionFileSpec.getResource('/schema/client-split-scalars').toURI())

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaDirectory(layout).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('example').clientStyle(ClientStyle.APOLLO_LEGACY)
                        .clientPackageLayout(ClientPackageLayout.SPLIT).operationPackages(OperationPackages.SOURCE)
                        .typeMappings([Big: 'java.lang.Long']).build()).build().generate()
        def stamped = packagesOf(result.files().find { it.path() == CodegenVersionFile.PATH })

        then:
        result.diagnostics().findAll { it.isError() }.empty
        result.files().find { it.path() == 'example/model/type/BigWire.java' }.content().contains('@Singleton')
        result.files().findAll { it.path().startsWith('example/model/type/') && !it.path().endsWith('package-info.java') }*.path() ==
                ['example/model/type/BigWire.java']
        stamped == serdePackages(result.files())
        stamped.contains('example.model.type')
    }

    private static final Path CLIENT_FIXTURE = Paths.get(CodegenVersionFileSpec.getResource('/schema/client-legacy-builders').toURI())

    /**
     * The packages of the generated sources that carry a Serde annotation, or that are a {@code @Singleton} scalar codec: the types and the
     * beans that a mapper has to find.
     */
    private static List<String> serdePackages(List<GeneratedFile> files) {
        files.findAll { !it.isResource() && (it.content().contains('Serdeable') || it.content().contains('@Singleton')) }
                *.path()*.replaceFirst('/[^/]+$', '')*.replace('/', '.').unique().sort()
    }

    private static List<String> packagesOf(GeneratedFile stamp) {
        def properties = new Properties()
        properties.load(new StringReader(stamp.content()))
        properties.getProperty('packages').split(',') as List
    }
}

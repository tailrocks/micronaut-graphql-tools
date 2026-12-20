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
package io.micronaut.graphql.tools.maven

import io.micronaut.graphql.tools.codegen.BeanConstructor
import io.micronaut.graphql.tools.codegen.ClientPackageLayout
import io.micronaut.graphql.tools.codegen.ClientStyle
import io.micronaut.graphql.tools.codegen.Compatibility
import io.micronaut.graphql.tools.codegen.DeprecatedRequiredInputs
import io.micronaut.graphql.tools.codegen.DuplicateOperations
import io.micronaut.graphql.tools.codegen.DuplicateTypes
import io.micronaut.graphql.tools.codegen.InputOmission
import io.micronaut.graphql.tools.codegen.InputStyle
import io.micronaut.graphql.tools.codegen.InterfaceAccessors
import io.micronaut.graphql.tools.codegen.Language
import io.micronaut.graphql.tools.codegen.Mode
import io.micronaut.graphql.tools.codegen.ModelFinality
import io.micronaut.graphql.tools.codegen.ModelStyle
import io.micronaut.graphql.tools.codegen.NameConstants
import io.micronaut.graphql.tools.codegen.OperationPackages
import io.micronaut.graphql.tools.codegen.SealedAbstractTypes
import io.micronaut.graphql.tools.codegen.Options
import io.micronaut.graphql.tools.codegen.RootContracts
import io.micronaut.graphql.tools.codegen.TypeContracts
import io.micronaut.graphql.tools.codegen.ScalarCompatibility
import io.micronaut.graphql.tools.codegen.UnmappedScalars
import org.apache.maven.artifact.DefaultArtifact
import org.apache.maven.artifact.handler.DefaultArtifactHandler
import org.apache.maven.execution.MavenSession
import org.apache.maven.model.io.xpp3.MavenXpp3Reader
import org.apache.maven.plugin.MojoFailureException
import org.apache.maven.plugin.testing.MojoRule
import org.apache.maven.project.DependencyResolutionResult
import org.apache.maven.project.DependencyResolutionRequest
import org.apache.maven.project.ProjectDependenciesResolver
import org.junit.Rule
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The binding of a pom configuration to the parameters of the mojo, and the source root that the goal registers for each language.
 * The harness reads the hand-written plugin.xml, so a wrong type, default or expression in it fails here.
 */
class GenerateMojoSpec extends Specification {

    @Rule
    MojoRule rule = new MojoRule()

    @TempDir
    Path dir

    def "a configuration that sets only the package has the default of every other option"() {
        when:
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName>')

        then:
        built.mojo.options() == Options.builder().packageName('example.api').build()
        built.mojo.@schemaDirectory == dir.resolve('src/main/resources/graphql').toFile()
        built.mojo.@outputDirectory == dir.resolve('target/generated-sources/graphql-tools').toFile()
        !built.mojo.@skip
    }

    def "the preset gives its defaults to the options that the configuration leaves out, and an explicit value wins"() {
        when:
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName><compatibility>THIRD_PARTY_CODEGEN</compatibility>'
                + extra)
        def options = built.mojo.options()

        then:
        options.modelStyle() == ModelStyle.BEAN
        options.resolverReturnType() == 'COMPLETION_STAGE'
        options.environmentParameter()
        options.throwsException() == throwing

        where:
        extra                                      | throwing
        ''                                         | true
        '<throwsException>false</throwsException>' | false
    }

    def "every option of a configuration reaches the options record"() {
        given:
        def built = MojoProject.create(rule, dir, '''
            <language>KOTLIN</language>
            <mode>SERVER</mode>
            <compatibility>THIRD_PARTY_CODEGEN</compatibility>
            <packageName>example.api</packageName>
            <modelPackage>example.m</modelPackage>
            <resolverPackage>example.r</resolverPackage>
            <namesPackage>example.n</namesPackage>
            <generatedAnnotation>jakarta.annotation.Generated</generatedAnnotation>
            <modelStyle>BEAN</modelStyle>
            <interfaceTypes><interfaceType>Node</interfaceType><interfaceType>Entity</interfaceType></interfaceTypes>
            <interfaceAccessors>FLUENT</interfaceAccessors>
            <openInterfaceTypes><openInterfaceType>Node</openInterfaceType></openInterfaceTypes>
            <sealedAbstractTypes>NEVER</sealedAbstractTypes>
            <inputOmission>ARGUMENT_VALUE</inputOmission>
            <omissionFields><omissionField>BookInput.*</omissionField><omissionField>*.note</omissionField></omissionFields>
            <typeNamePrefix>Gql</typeNamePrefix>
            <typeNameSuffix>Dto</typeNameSuffix>
            <nullableAnnotation>example.Nullable</nullableAnnotation>
            <rootContracts>NONE</rootContracts>
            <contractNameTemplate>{Operation}{Field}</contractNameTemplate>
            <typeContractNameTemplate>{Type}Contract</typeContractNameTemplate>
            <kotlinSuspend>true</kotlinSuspend>
            <subscriptionReturnType>kotlinx.coroutines.flow.Flow</subscriptionReturnType>
            <resolverReturnType>java.util.concurrent.CompletableFuture</resolverReturnType>
            <asyncResolverFields><asyncResolverField>Query</asyncResolverField></asyncResolverFields>
            <environmentParameter>true</environmentParameter>
            <throwsException>true</throwsException>
            <optionalForNullable>true</optionalForNullable>
            <dataFetcherResultFields><dataFetcherResultField>Query.book</dataFetcherResultField><dataFetcherResultField>Book.reviews[]</dataFetcherResultField></dataFetcherResultFields>
            <directiveAnnotations><auth>example.Secured("{{role}}")</auth></directiveAnnotations>
            <identifierMappings><Book.case>caseValue</Book.case></identifierMappings>
            <dataLoaderParameters><Book.author>authorLoader&lt;Long, Author&gt;</Book.author></dataLoaderParameters>
            <contractAnnotations><contractAnnotation>example.Audited</contractAnnotation></contractAnnotations>
            <modelAnnotations><modelAnnotation>example.Documented</modelAnnotation></modelAnnotations>
            <modelInterfaces><modelInterface>java.io.Serializable</modelInterface></modelInterfaces>
            <typeContracts>PER_FIELD</typeContracts>
            <resolverFields><resolverField>Book.author</resolverField><resolverField>@lazy</resolverField></resolverFields>
            <parameterizedFieldResolvers>false</parameterizedFieldResolvers>
            <interfaceContracts>true</interfaceContracts>
            <typeMappings><Date>java.time.LocalDate</Date><Book.title>example.Title</Book.title></typeMappings>
            <typeMappingsFromDependencies>false</typeMappingsFromDependencies>
            <generateBindingIndex>true</generateBindingIndex>
            <beanConstructor>ALL_ARGS</beanConstructor>
            <inputStyle>BEAN</inputStyle>
            <scalarWireForms><Moment>EPOCH_MILLIS</Moment></scalarWireForms>
            <unmappedScalars>OBJECT</unmappedScalars>
            <scalarCompatibility>GRAPHQL_JAVA_DATETIME</scalarCompatibility>
            <scalarCodecs><Color>example.ColorCodec</Color></scalarCodecs>
            <nameConstants>TYPES</nameConstants>
            <includes><include>**/*.gql</include></includes>
            <excludes><exclude>**/draft/**</exclude></excludes>
            <commentsAsDescriptions>true</commentsAsDescriptions>
            <operationIncludes><operationInclude>ops/**/*.graphql</operationInclude></operationIncludes>
            <operationExcludes><operationExclude>**/draft/**</operationExclude></operationExcludes>
            <generateInterface>true</generateInterface>
            <generateClientClass>true</generateClientClass>
            <clientClass>BookApi</clientClass>
            <clientStyle>APOLLO_LEGACY</clientStyle>
            <clientPackageLayout>SPLIT</clientPackageLayout>
            <operationPackages>SOURCE</operationPackages>
            <typePackage>example.types</typePackage>
            <fragmentPackage>example.parts</fragmentPackage>
            <clientInterface>BookClient</clientInterface>
            <clientId>books</clientId>
            <clientSchema>books-schema</clientSchema>
            <duplicateTypes>MERGE</duplicateTypes>
            <duplicateOperations>DEDUPLICATE</duplicateOperations>
            <deprecatedRequiredInputs>ALLOW</deprecatedRequiredInputs>
            <schemaMaxTokens>250000</schemaMaxTokens>
            <warningsAsErrors>true</warningsAsErrors>
            <referenceDirectory>reviewed/java</referenceDirectory>
            <refresh>true</refresh>
            <modelFinality>OPEN</modelFinality>
        ''')
        def optionNames = Options.recordComponents*.name as Set
        def pom = Files.newBufferedReader(dir.resolve('pom.xml')).withCloseable { new MavenXpp3Reader().read(it) }
        def plugin = pom.build.plugins.find { it.artifactId == 'micronaut-graphql-tools-maven-plugin' }

        expect:
        (plugin.configuration.children*.name as Set) == optionNames
        (built.mojo.optionMap().keySet().collect { it.tokenize('.')[0] } as Set) == optionNames
        built.mojo.options() == Options.builder().referenceDirectory('reviewed/java').refresh(true)
                .language(Language.KOTLIN).compatibility(Compatibility.THIRD_PARTY_CODEGEN).mode(Mode.SERVER).packageName('example.api').modelPackage('example.m')
                .resolverPackage('example.r').namesPackage('example.n').generatedAnnotation('jakarta.annotation.Generated')
                .modelStyle(ModelStyle.BEAN).interfaceTypes(['Node', 'Entity']).interfaceAccessors(InterfaceAccessors.FLUENT).openInterfaceTypes(['Node']).sealedAbstractTypes(SealedAbstractTypes.NEVER).inputOmission(InputOmission.ARGUMENT_VALUE)
                .omissionFields(['BookInput.*', '*.note']).typeNamePrefix('Gql').typeNameSuffix('Dto')
                .nullableAnnotation('example.Nullable').rootContracts(RootContracts.NONE).contractNameTemplate('{Operation}{Field}').typeContractNameTemplate('{Type}Contract')
                .kotlinSuspend(true).subscriptionReturnType('kotlinx.coroutines.flow.Flow')
                .resolverReturnType('java.util.concurrent.CompletableFuture').asyncResolverFields(['Query'])
                .environmentParameter(true).throwsException(true).optionalForNullable(true)
                .dataFetcherResultFields(['Query.book', 'Book.reviews[]'])
                .directiveAnnotations([auth: 'example.Secured("{{role}}")']).identifierMappings(['Book.case': 'caseValue'])
                .dataLoaderParameters(['Book.author': 'authorLoader<Long, Author>'])
                .contractAnnotations(['example.Audited'])
                .modelAnnotations(['example.Documented']).modelInterfaces(['java.io.Serializable'])
                .typeContracts(TypeContracts.PER_FIELD).resolverFields(['Book.author', '@lazy']).parameterizedFieldResolvers(false)
                .interfaceContracts(true)
                .typeMappings([Date: 'java.time.LocalDate', 'Book.title': 'example.Title']).typeMappingsFromDependencies(false)
                .scalarWireForms([Moment: 'EPOCH_MILLIS']).unmappedScalars(UnmappedScalars.OBJECT).scalarCompatibility(ScalarCompatibility.GRAPHQL_JAVA_DATETIME).scalarCodecs([Color: 'example.ColorCodec'])
                .nameConstants(NameConstants.TYPES).includes(['**/*.gql']).excludes(['**/draft/**'])
                .commentsAsDescriptions(true).operationIncludes(['ops/**/*.graphql']).operationExcludes(['**/draft/**'])
                .generateInterface(true).generateClientClass(true).clientClass('BookApi').clientStyle(ClientStyle.APOLLO_LEGACY).clientPackageLayout(ClientPackageLayout.SPLIT)
                .operationPackages(OperationPackages.SOURCE).typePackage('example.types').fragmentPackage('example.parts').clientInterface('BookClient').clientId('books').clientSchema('books-schema')
                .duplicateTypes(DuplicateTypes.MERGE).duplicateOperations(DuplicateOperations.DEDUPLICATE)
                .deprecatedRequiredInputs(DeprecatedRequiredInputs.ALLOW).generateBindingIndex(true).schemaMaxTokens(250000).warningsAsErrors(true).modelFinality(ModelFinality.OPEN)
                .beanConstructor(BeanConstructor.ALL_ARGS).inputStyle(InputStyle.BEAN)
                .referenceDirectory('reviewed/java').refresh(true).build()
    }

    def "the string form of the parameters is the string form of the options"() {
        when:
        def built = MojoProject.create(rule, dir, '''
            <language>GROOVY</language><packageName>example.api</packageName>
            <typeMappings><Date>java.time.LocalDate</Date></typeMappings>
            <excludes><exclude>a</exclude></excludes>
        ''')

        then:
        Options.fromMap(built.mojo.optionMap()).options().toMap() == built.mojo.options().toMap()
        built.mojo.options().toMap() == [language: 'GROOVY', packageName: 'example.api', 'typeMappings.Date': 'java.time.LocalDate',
                                         'excludes.size': '1', 'excludes.0': 'a']
    }

    def "scalarWireForms is the wire form of the custom scalars of a client"() {
        when:
        def built = MojoProject.create(rule, dir, '''
            <mode>CLIENT</mode><packageName>example.api</packageName>
            <scalarWireForms><Big>STRING</Big><Moment>EPOCH_MILLIS</Moment></scalarWireForms>
        ''')

        then:
        built.mojo.options().scalarWireForms() == [Big: 'STRING', Moment: 'EPOCH_MILLIS']
        built.mojo.options().toMap()['scalarWireForms.Moment'] == 'EPOCH_MILLIS'
    }

    def "unmappedScalars and scalarCodecs are the unmapped scalar rule and the codec classes of a client"() {
        when:
        def built = MojoProject.create(rule, dir, '''
            <mode>CLIENT</mode><packageName>example.api</packageName>
            <unmappedScalars>OBJECT</unmappedScalars>
            <scalarCodecs><Color>example.ColorCodec</Color></scalarCodecs>
        ''')

        then:
        built.mojo.options().unmappedScalars() == UnmappedScalars.OBJECT
        built.mojo.options().scalarCodecs() == [Color: 'example.ColorCodec']
        built.mojo.options().toMap()['scalarCodecs.Color'] == 'example.ColorCodec'
    }

    def "scalarCompatibility is the wire profile of the date and time scalars of a client, NONE when it is not set"() {
        when:
        def set = MojoProject.create(rule, dir, '<mode>CLIENT</mode><packageName>example.api</packageName><scalarCompatibility>GRAPHQL_JAVA_DATETIME</scalarCompatibility>')
        def unset = MojoProject.create(rule, dir, '<mode>CLIENT</mode><packageName>example.api</packageName>')

        then:
        set.mojo.options().scalarCompatibility() == ScalarCompatibility.GRAPHQL_JAVA_DATETIME
        set.mojo.options().toMap()['scalarCompatibility'] == 'GRAPHQL_JAVA_DATETIME'
        unset.mojo.options().scalarCompatibility() == ScalarCompatibility.NONE
        !unset.mojo.options().toMap().containsKey('scalarCompatibility')
    }

    def "an empty element is an absent value, so none stands for no annotation"() {
        when:
        def empty = MojoProject.create(rule, dir, '<packageName>example.api</packageName><generatedAnnotation></generatedAnnotation>')
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName><generatedAnnotation>none</generatedAnnotation><nullableAnnotation>none</nullableAnnotation>')

        then:
        empty.mojo.options().generatedAnnotation() == Options.DEFAULT_GENERATED_ANNOTATION
        built.mojo.options().generatedAnnotation() == ''
        built.mojo.options().nullableAnnotation() == ''
    }

    def "an invalid option value fails the goal and names the option"() {
        when:
        MojoProject.create(rule, dir, '<packageName>example.api</packageName><modelStyle>CLASS</modelStyle>').mojo.options()

        then:
        thrown(MojoFailureException)
    }

    def "a modelInterfaces name that is a class fails the goal and writes nothing"() {
        given:
        def built = MojoProject.create(rule, dir,
                '<packageName>example.api</packageName><modelInterfaces><modelInterface>java.lang.String</modelInterface></modelInterfaces>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query { name: String }'])

        when:
        built.mojo.execute()

        then:
        thrown(MojoFailureException)
        !java.nio.file.Files.exists(dir.resolve('target/generated-sources/graphql-tools/.graphql-tools-generated'))
    }

    def "a JDK interface and a name that is not on the class path are added to the models"() {
        given:
        def built = MojoProject.create(rule, dir,
                '<packageName>example.api</packageName><modelInterfaces><modelInterface>java.io.Serializable</modelInterface>'
                        + '<modelInterface>example.Marker</modelInterface></modelInterfaces>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query { pet: Pet } type Pet { name: String }'])

        when:
        built.mojo.execute()

        then:
        def pet = java.nio.file.Files.readString(dir.resolve('target/generated-sources/graphql-tools/java/example/api/model/Pet.java'))
        pet.contains('Serializable') && pet.contains('example.Marker')
    }

    def "the source root of #language is its directory under the output directory"() {
        given:
        def built = MojoProject.create(rule, dir, "<language>${language}</language><packageName>example.api</packageName>",
                ['src/main/resources/graphql/schema.graphqls': 'type Query { a: String }'])

        when:
        built.mojo.execute()

        then:
        built.project.compileSourceRoots.contains(dir.resolve("target/generated-sources/graphql-tools/${directory}").toString())

        where:
        language | directory
        'JAVA'   | 'java'
        'KOTLIN' | 'kotlin'
        'GROOVY' | 'groovy'
    }

    def "a custom output directory is the base of the source root"() {
        given:
        def built = MojoProject.create(rule, dir,
                '<packageName>example.api</packageName><outputDirectory>${project.basedir}/gen</outputDirectory>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query { a: String }'])

        when:
        built.mojo.execute()

        then:
        built.project.compileSourceRoots.contains(dir.resolve('gen/java').toString())
    }

    def "skip leaves the project untouched"() {
        given:
        def built = MojoProject.create(rule, dir, '<skip>true</skip>')

        when:
        built.mojo.execute()

        then:
        built.project.compileSourceRoots == [dir.resolve('src/main/java').toString()]
        !java.nio.file.Files.exists(dir.resolve('target'))
    }

    def "a missing schema directory fails the goal"() {
        given:
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName>')

        when:
        built.mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('schema directory')
    }

    def "a syntax error in a schema file fails the goal and writes nothing"() {
        given:
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query {'])

        when:
        built.mojo.execute()

        then:
        thrown(MojoFailureException)
        !java.nio.file.Files.exists(dir.resolve('target/generated-sources/graphql-tools/.graphql-tools-generated'))
    }

    def "an empty selection is a warning, removes the stale files and does not fail"() {
        given:
        def output = dir.resolve('target/generated-sources/graphql-tools')
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName>',
                ['src/main/resources/graphql/notes.txt': 'not a schema'])
        GeneratedSources.reconcile(output, 'old', ['java/example/Old.java': 'class Old {}'])

        when:
        built.mojo.execute()

        then:
        noExceptionThrown()
        !java.nio.file.Files.exists(output.resolve('java/example/Old.java'))
        GeneratedSources.readManifest(output).files() == []
    }

    def "an unreadable schema file fails the goal with the diagnostic code"() {
        given:
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query { a: String }'])
        def file = dir.resolve('src/main/resources/graphql/schema.graphqls')
        java.nio.file.Files.setPosixFilePermissions(file, [] as Set)
        org.junit.Assume.assumeFalse('a file owner who can read anything', java.nio.file.Files.isReadable(file))

        when:
        built.mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('[schema-file-unreadable]')

        cleanup:
        java.nio.file.Files.setPosixFilePermissions(file, ['OWNER_READ', 'OWNER_WRITE'].collect { java.nio.file.attribute.PosixFilePermission.valueOf(it) } as Set)
    }

    def "a missing package name fails the goal even when no schema file matches"() {
        given:
        def built = MojoProject.create(rule, dir, '', ['src/main/resources/graphql/notes.txt': 'nothing'])

        when:
        built.mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('invalid')
        !java.nio.file.Files.exists(dir.resolve('target/generated-sources/graphql-tools'))
    }

    def "an unreadable subdirectory of the schema directory fails the goal with the diagnostic code"() {
        given:
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query { a: String }',
                 'src/main/resources/graphql/locked/other.graphqls': 'type Other { a: String }'])
        def locked = dir.resolve('src/main/resources/graphql/locked')
        java.nio.file.Files.setPosixFilePermissions(locked, [] as Set)
        org.junit.Assume.assumeFalse('a file owner who can list anything', java.nio.file.Files.isReadable(locked))

        when:
        built.mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('[schema-file-unreadable]')

        cleanup:
        java.nio.file.Files.setPosixFilePermissions(locked, java.nio.file.attribute.PosixFilePermissions.fromString('rwx------'))
    }

    def "a bracket in a glob is a literal character and a directory wildcard matches no directory, as in the generator"() {
        given:
        def built = MojoProject.create(rule, dir,
                '<packageName>example.api</packageName><includes><include>a/**/b[1].graphqls</include></includes>',
                ['src/main/resources/graphql/a/b[1].graphqls': 'type Query { a: String }',
                 'src/main/resources/graphql/a/x/b1.graphqls': 'this is not graphql'])

        when:
        built.mojo.execute()

        then:
        noExceptionThrown()
        GeneratedSources.readManifest(dir.resolve('target/generated-sources/graphql-tools')) != null
    }

    private MojoProject withDependency(String configuration) {
        def jar = dir.resolve('libs/lib.jar')
        Files.createDirectories(jar.parent)
        new ZipOutputStream(Files.newOutputStream(jar)).withCloseable { zip ->
            zip.putNextEntry(new ZipEntry('META-INF/micronaut-graphql-tools/type-mappings.properties'))
            zip.write('Pet=org.lib.Pet\nMoney=org.lib.Money\n'.getBytes('UTF-8'))
            zip.closeEntry()
        }
        def built = MojoProject.create(rule, dir, "<packageName>example.api</packageName>${configuration}",
                ['src/main/resources/graphql/schema.graphqls': 'type Query { pet: Pet  price: Money }\nscalar Money'])
        def artifact = new DefaultArtifact('org.lib', 'lib', '1.0', 'system', 'jar', null, new DefaultArtifactHandler(type: 'jar', addedToClasspath: true))
        artifact.file = jar.toFile()
        def dependency = new org.apache.maven.model.Dependency()
        dependency.groupId = 'org.lib'
        dependency.artifactId = 'lib'
        dependency.version = '1.0'
        dependency.scope = 'system'
        dependency.systemPath = jar.toString()
        built.project.dependencies = [dependency]
        built.project.dependencyArtifacts = [artifact] as Set
        def resolvedArtifact = new org.eclipse.aether.artifact.DefaultArtifact('org.lib', 'lib', '', 'jar', '1.0',
                [(org.eclipse.aether.artifact.ArtifactProperties.CONSTITUTES_BUILD_PATH): 'true',
                 (org.eclipse.aether.artifact.ArtifactProperties.LOCAL_PATH): jar.toString()], jar.toFile())
        def resolution = Stub(DependencyResolutionResult) {
            getResolvedDependencies() >> [new org.eclipse.aether.graph.Dependency(resolvedArtifact, 'system')]
            getDependencyGraph() >> null
        }
        built.mojo.@session = Stub(MavenSession) {
            getProjects() >> [built.project]
            getRepositorySession() >> null
        }
        built.mojo.@projectDependenciesResolver = Stub(ProjectDependenciesResolver) {
            resolve(_ as DependencyResolutionRequest) >> resolution
        }
        built
    }

    def "a type that a dependency of the compile class path maps needs no typeMappings entry, and the mappings file of the module is a resource"() {
        given:
        def built = withDependency('')

        when:
        built.mojo.execute()

        then:
        def resources = dir.resolve('target/generated-sources/graphql-tools/resources')
        built.project.resources*.directory.contains(resources.toString())
        Files.readString(resources.resolve('META-INF/micronaut-graphql-tools/type-mappings.properties')).contains('Money=org.lib.Money')
    }

    def "the expected binding manifest remains a filtered resource when type mappings are not published"() {
        given:
        def built = MojoProject.create(rule, dir,
                '<packageName>example.api</packageName><publishTypeMappings>false</publishTypeMappings><generateBindingIndex>true</generateBindingIndex>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query { ping: String }'])

        when:
        built.mojo.execute()

        then:
        def resources = dir.resolve('target/generated-sources/graphql-tools/resources')
        def candidatePath = 'META-INF/micronaut-graphql-tools/binding-index/example/api/resolver/binding-index.expected'
        def resource = built.project.resources.find { it.directory == resources.toString() }
        resource != null
        resource.includes == ['META-INF/micronaut-graphql-tools/binding-index/**/*.expected']
        Files.isRegularFile(resources.resolve(candidatePath))
        Files.readString(resources.resolve(candidatePath)).contains('# schema-sha256: ')
        !Files.exists(resources.resolve('META-INF/micronaut-graphql-tools/type-mappings.properties'))
        !Files.exists(resources.resolve('META-INF/micronaut-graphql-tools/codegen.properties'))
    }

    def "with typeMappingsFromDependencies off the dependencies are not read"() {
        given:
        def built = withDependency('<typeMappingsFromDependencies>false</typeMappingsFromDependencies>')

        when:
        built.mojo.execute()

        then:
        def failure = thrown(MojoFailureException)
        failure.message.contains('code generation failed')
    }

    def "a changed class path entry invalidates the up-to-date check when modelInterfaces is set"() {
        given:
        def messages = []
        def configuration = '<packageName>example.api</packageName><typeMappingsFromDependencies>false</typeMappingsFromDependencies>' +
                '<modelInterfaces><modelInterface>example.Marker</modelInterface></modelInterfaces>'
        def first = withClassDirectory(configuration, 'libs/first', 'public interface Marker {}', messages)
        first.mojo.execute()
        messages.clear()
        def second = withClassDirectory(configuration, 'libs/second', 'public class Marker {}', messages)

        when:
        second.mojo.execute()

        then:
        thrown(MojoFailureException)
        messages.any { it.contains('is a class') } && !messages.any { it.contains('up to date') }
    }

    def "an in-place change of a class on an unchanged class-path entry invalidates the up-to-date check when modelInterfaces is set"() {
        given:
        def messages = []
        def configuration = '<packageName>example.api</packageName><typeMappingsFromDependencies>false</typeMappingsFromDependencies>' +
                '<modelInterfaces><modelInterface>example.Marker</modelInterface></modelInterfaces>'
        withClassDirectory(configuration, 'libs/same', 'public interface Marker {}', messages).mojo.execute()
        messages.clear()
        def again = withClassDirectory(configuration, 'libs/same', 'public class Marker {}', messages)

        when:
        again.mojo.execute()

        then:
        thrown(MojoFailureException)
        messages.any { it.contains('is a class') } && !messages.any { it.contains('up to date') }
    }

    private MojoProject withClassDirectory(String configuration, String directory, String source, List<String> messages) {
        def root = Files.createDirectories(dir.resolve(directory))
        def file = root.resolve('example/Marker.java')
        Files.createDirectories(file.parent)
        Files.writeString(file, 'package example; ' + source)
        assert javax.tools.ToolProvider.systemJavaCompiler.run(null, null, null, file.toString()) == 0
        Files.delete(file)
        def built = MojoProject.create(rule, dir, configuration,
                ['src/main/resources/graphql/schema.graphqls': 'type Query { name: String }'])
        built.mojo.setLog(new org.apache.maven.plugin.logging.SystemStreamLog() {
            @Override
            void info(CharSequence content) {
                messages << content.toString()
            }

            @Override
            void error(CharSequence content) {
                messages << content.toString()
            }
        })
        def artifact = new DefaultArtifact('org.lib', 'classes', '1.0', 'system', 'jar', null, new DefaultArtifactHandler(type: 'jar', addedToClasspath: true))
        artifact.file = root.toFile()
        def dependency = new org.apache.maven.model.Dependency()
        dependency.groupId = 'org.lib'
        dependency.artifactId = 'classes'
        dependency.version = '1.0'
        dependency.scope = 'system'
        dependency.systemPath = root.toString()
        built.project.dependencies = [dependency]
        built.project.dependencyArtifacts = [artifact] as Set
        def resolvedArtifact = new org.eclipse.aether.artifact.DefaultArtifact('org.lib', 'classes', '', 'jar', '1.0',
                [(org.eclipse.aether.artifact.ArtifactProperties.CONSTITUTES_BUILD_PATH): 'true',
                 (org.eclipse.aether.artifact.ArtifactProperties.LOCAL_PATH): root.toString()], root.toFile())
        def resolution = Stub(DependencyResolutionResult) {
            getResolvedDependencies() >> [new org.eclipse.aether.graph.Dependency(resolvedArtifact, 'system')]
            getDependencyGraph() >> null
        }
        built.mojo.@session = Stub(MavenSession) {
            getProjects() >> [built.project]
            getRepositorySession() >> null
        }
        built.mojo.@projectDependenciesResolver = Stub(ProjectDependenciesResolver) {
            resolve(_ as DependencyResolutionRequest) >> resolution
        }
        built
    }

    def "the classes of the project itself are not given to the generator"() {
        given:
        def built = MojoProject.create(rule, dir, '<packageName>example.api</packageName>',
                ['src/main/resources/graphql/schema.graphqls': 'type Query { pet: Pet }\ntype Pet { name: String }'])
        def own = Files.createDirectories(dir.resolve('target/classes/META-INF/micronaut-graphql-tools'))
        Files.writeString(own.resolve('type-mappings.properties'), 'Pet=org.stale.Pet\n')

        expect:
        built.mojo.dependencyPaths().every { !it.startsWith(dir.resolve('target/classes')) }
    }
}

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

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class OptionsSpec extends Specification {

    def "the defaults are the ones of the design"() {
        when:
        def o = Options.builder().packageName('com.example').build()

        then:
        o.language() == Language.JAVA
        o.mode() == Mode.SERVER
        o.modelStyle() == ModelStyle.RECORD
        o.nameConstants() == NameConstants.FIELDS
        o.sealedAbstractTypes() == SealedAbstractTypes.AUTO
        o.inputOmission() == InputOmission.NONE
        o.beanConstructor() == BeanConstructor.NONE
        o.inputStyle() == InputStyle.RECORD
        o.interfaceAccessors() == InterfaceAccessors.FOLLOW_MODEL_STYLE
        o.omissionFields() == []
        o.generatedAnnotation() == 'javax.annotation.processing.Generated'
        o.nullableAnnotation() == 'org.jspecify.annotations.Nullable'
        o.rootContracts()
        !o.generateInterface()
        !o.generateBindingIndex()
        o.clientInterface() == 'Client'
        o.clientId() == ''
        o.clientSchema() == ''
        o.contractNameTemplate() == '{Field}{Operation}Resolver'
        o.typeContractNameTemplate() == ''
        !o.kotlinSuspend()
        o.subscriptionReturnType() == 'org.reactivestreams.Publisher'
        o.resolverReturnType() == 'PLAIN'
        o.asyncResolverFields().empty
        !o.environmentParameter()
        !o.throwsException()
        !o.optionalForNullable()
        o.dataFetcherResultFields().empty
        o.includes() == ['**/*.graphqls', '**/*.graphql']
        o.excludes().empty
        o.interfaceTypes().empty
        o.typeMappings().isEmpty()
        !o.commentsAsDescriptions()
        o.effectiveModelPackage() == 'com.example.model'
        o.effectiveResolverPackage() == 'com.example.resolver'
        o.effectiveNamesPackage() == 'com.example.names'
        o.validate().empty
    }

    def "the client mode defaults the nullable annotation to JSpecify"() {
        expect:
        Options.builder().packageName('p').mode(Mode.CLIENT).build().nullableAnnotation() == 'org.jspecify.annotations.Nullable'
        Options.builder().packageName('p').mode(Mode.CLIENT).nullableAnnotation('a.B').build().nullableAnnotation() == 'a.B'
    }

    def "the Groovy language defaults the nullable annotation to the declaration annotation of Micronaut, as Groovy's stubs reject a type annotation"() {
        expect:
        Options.builder().packageName('p').language(Language.GROOVY).build().nullableAnnotation() == 'io.micronaut.core.annotation.Nullable'
        Options.builder().packageName('p').language(Language.GROOVY).build().nullableAnnotation() == Options.DEFAULT_GROOVY_NULLABLE_ANNOTATION
        Options.builder().packageName('p').language(Language.JAVA).build().nullableAnnotation() == 'org.jspecify.annotations.Nullable'
        Options.builder().packageName('p').language(Language.KOTLIN).build().nullableAnnotation() == 'org.jspecify.annotations.Nullable'
        Options.defaultNullableAnnotation(Language.GROOVY, Mode.SERVER) == 'io.micronaut.core.annotation.Nullable'
        Options.defaultNullableAnnotation(Language.JAVA, Mode.CLIENT) == 'org.jspecify.annotations.Nullable'
    }

    def "an explicit nullable annotation wins over the Groovy default, JSpecify and none included"() {
        expect:
        Options.builder().packageName('p').language(Language.GROOVY).nullableAnnotation(value).build().nullableAnnotation() == value

        where:
        value << ['org.jspecify.annotations.Nullable', 'a.B', '']
    }

    def "the Groovy default is read from a map without the key, and a Groovy option set round-trips"() {
        given:
        def groovy = Options.builder().packageName('p').language(Language.GROOVY).build()
        def jspecify = Options.builder().packageName('p').language(Language.GROOVY)
                .nullableAnnotation('org.jspecify.annotations.Nullable').build()

        expect:
        Options.fromMap([language: 'GROOVY']).options().nullableAnnotation() == 'io.micronaut.core.annotation.Nullable'
        Options.fromMap([language: 'GROOVY', nullableAnnotation: 'org.jspecify.annotations.Nullable']).options().nullableAnnotation() ==
                'org.jspecify.annotations.Nullable'
        Options.fromMap(OptionsForm.toMap(groovy)).options() == groovy
        Options.fromMap(OptionsForm.toMap(jspecify)).options() == jspecify
        !OptionsForm.toMap(groovy).containsKey('nullableAnnotation')
        OptionsForm.toMap(jspecify).nullableAnnotation == 'org.jspecify.annotations.Nullable'
    }

    def "a generated binding index is a server-only opt-in"() {
        expect:
        Options.builder().packageName('com.example').generateBindingIndex(true).build().validate().empty
        Options.builder().packageName('com.example').mode(Mode.CLIENT).generateBindingIndex(true).build().validate()*.optionName() ==
                ['generateBindingIndex']
    }

    def "the string form of the defaults lists only the package name"() {
        expect:
        Options.builder().packageName('com.example').build().toMap() == [packageName: 'com.example']
        Options.builder().build().toMap() == [:]
        Options.builder().packageName('com.example').generateBindingIndex(true).build().toMap().generateBindingIndex == 'true'
    }

    def "the string form lists only non-default values, in key order"() {
        when:
        def map = Options.builder().packageName('com.example').language(Language.KOTLIN).kotlinSuspend(true)
                .typeMappings([Date: 'java.time.LocalDate', 'Query.now': 'java.time.Instant']).includes(['a/*.graphqls'])
                .excludes(['x']).build().toMap()

        then:
        map.keySet() as List == ['excludes.0', 'excludes.size', 'includes.0', 'includes.size', 'kotlinSuspend', 'language',
                                 'packageName', 'typeMappings.Date', 'typeMappings.Query.now']
        map['excludes.size'] == '1'
        map['kotlinSuspend'] == 'true'
        map['language'] == 'KOTLIN'
        map['typeMappings.Query.now'] == 'java.time.Instant'
    }

    def "the string form is immutable"() {
        when:
        Options.builder().packageName('p').build().toMap().put('x', 'y')

        then:
        thrown(UnsupportedOperationException)
    }

    def "the round trip through the string form is lossless: #name"() {
        expect:
        def result = Options.fromMap(options.toMap())
        result.diagnostics().empty
        result.options() == options

        where:
        name                       | options
        'defaults'                 | Options.builder().build()
        'package only'             | Options.builder().packageName('com.example').build()
        'everything changed'       | everything()
        'client with Micronaut nullable' | Options.builder().mode(Mode.CLIENT).nullableAnnotation('io.micronaut.core.annotation.Nullable').build()
        'server with Micronaut nullable' | Options.builder().nullableAnnotation('io.micronaut.core.annotation.Nullable').build()
        'client, nullable none'    | Options.builder().mode(Mode.CLIENT).nullableAnnotation('').build()
        'data loader parameters'   | Options.builder().dataLoaderParameters(['Book.author': 'authorLoader<Long, Author>']).build()
        'empty includes'           | Options.builder().includes([]).build()
        'empty element and spaces' | Options.builder().excludes(['', ' a b ']).interfaceTypes(['A']).build()
        'an empty mapping key'     | Options.builder().typeMappings(['': 'a.B']).build()
        'a key that looks like a list' | Options.builder().typeMappings(['size': 'a.B', '0': 'a.C']).build()
    }

    def "the round trip holds for every combination of the enums and booleans"() {
        expect:
        [Language.values(), Mode.values(), ModelStyle.values(), NameConstants.values(), SealedAbstractTypes.values(), InputOmission.values(), RootContracts.values(), [true, false]].combinations().every {
            def o = Options.builder().packageName('p').language(it[0]).mode(it[1]).modelStyle(it[2]).nameConstants(it[3])
                    .sealedAbstractTypes(it[4]).inputOmission(it[5]).rootContracts(it[6]).commentsAsDescriptions(it[7]).build()
            Options.fromMap(o.toMap()).options() == o
        }
    }

    def "the options are immutable"() {
        given:
        def list = ['a']
        def map = [A: 'a.B']
        def o = Options.builder().includes(list).typeMappings(map).build()

        when:
        list << 'b'
        map.C = 'c.D'

        then:
        o.includes() == ['a']
        o.typeMappings() == [A: 'a.B']

        when:
        o.includes().add('x')

        then:
        thrown(UnsupportedOperationException)

        when:
        o.typeMappings().put('x', 'y')

        then:
        thrown(UnsupportedOperationException)
    }

    def "toBuilder keeps every value"() {
        expect:
        everything().toBuilder().build() == everything()
    }

    def "an absent key has its default and the mode decides the nullable default"() {
        expect:
        Options.fromMap([mode: 'CLIENT']).options().nullableAnnotation() == 'org.jspecify.annotations.Nullable'
        Options.fromMap([:]).options() == Options.builder().build()
    }

    def "fromMap names the option of #key = #value"() {
        when:
        def result = Options.fromMap([(key): value])

        then:
        result.hasErrors()
        result.diagnostics().size() == 1
        result.diagnostics()[0].optionName() == key
        result.diagnostics()[0].code() == code
        result.diagnostics()[0].message().contains(key)

        where:
        key                | value    | code
        'language'         | 'SCALA'  | Diagnostic.INVALID_OPTION_VALUE
        'mode'             | 'both'   | Diagnostic.INVALID_OPTION_VALUE
        'modelStyle'       | ''       | Diagnostic.INVALID_OPTION_VALUE
        'interfaceAccessors' | 'LOUD'   | Diagnostic.INVALID_OPTION_VALUE
        'nameConstants'    | 'ALL'    | Diagnostic.INVALID_OPTION_VALUE
        'sealedAbstractTypes' | 'ALWAYS' | Diagnostic.INVALID_OPTION_VALUE
        'inputOmission'    | 'ALWAYS' | Diagnostic.INVALID_OPTION_VALUE
        'rootContracts'    | 'false'    | Diagnostic.INVALID_OPTION_VALUE
        'kotlinSuspend'    | 'TRUE'   | Diagnostic.INVALID_OPTION_VALUE
        'includes.size'    | 'many'   | Diagnostic.INVALID_OPTION_VALUE
        'excludes.size'    | '-1'     | Diagnostic.INVALID_OPTION_VALUE
        'packge'           | 'a.b'    | Diagnostic.UNKNOWN_OPTION
        'typeMappings'     | 'a.B'    | Diagnostic.UNKNOWN_OPTION
    }

    def "an invalid enum value lists the valid ones"() {
        expect:
        Options.fromMap([language: 'SCALA']).diagnostics()[0].message().contains('[JAVA, KOTLIN, GROOVY]')
    }

    def "a list with a missing element names the element, and an element past the size is unknown"() {
        when:
        def result = Options.fromMap(['includes.size': '2', 'includes.0': 'a', 'excludes.size': '0', 'excludes.0': 'x'])

        then:
        result.diagnostics()*.optionName() == ['includes.1', 'excludes.0']
        result.diagnostics()*.code() == [Diagnostic.MISSING_OPTION, Diagnostic.UNKNOWN_OPTION]
        result.options().includes() == Options.DEFAULT_INCLUDES
    }

    def "list elements without a size name the size"() {
        when:
        def result = Options.fromMap(['includes.0': 'a'])

        then:
        result.diagnostics()*.optionName() == ['includes.size']
        result.diagnostics()*.code() == [Diagnostic.MISSING_OPTION]
    }

    def "a value that is invalid keeps the default and the others are read"() {
        when:
        def result = Options.fromMap([language: 'SCALA', packageName: 'p', modelStyle: 'BEAN'])

        then:
        result.options().language() == Language.JAVA
        result.options().packageName() == 'p'
        result.options().modelStyle() == ModelStyle.BEAN
        result.diagnostics().size() == 1
    }

    def "unknown keys are reported in key order"() {
        expect:
        Options.fromMap([zeta: '1', alpha: '2']).diagnostics()*.optionName() == ['alpha', 'zeta']
    }

    def "a null value is a diagnostic, not an exception"() {
        when:
        def result = Options.fromMap([language: null])

        then:
        result.diagnostics()*.optionName() == ['language']
    }

    def "validate reports #option for #changed"() {
        when:
        def diagnostics = changed.validate()

        then:
        diagnostics*.optionName() == [option]
        diagnostics[0].isError()
        diagnostics[0].message().contains(option)

        where:
        changed                                                                            | option
        Options.builder().build()                                                          | 'packageName'
        base().packageName('com.1bad').build()                                             | 'packageName'
        base().packageName('com.class.x').build()                                          | 'packageName'
        base().modelPackage('a..b').build()                                                | 'modelPackage'
        base().resolverPackage('not valid').build()                                        | 'resolverPackage'
        base().namesPackage('a-b').build()                                                 | 'namesPackage'
        base().generatedAnnotation('a.').build()                                           | 'generatedAnnotation'
        base().nullableAnnotation('1').build()                                             | 'nullableAnnotation'
        base().subscriptionReturnType('').build()                                          | 'subscriptionReturnType'
        base().typeNamePrefix('a b').build()                                               | 'typeNamePrefix'
        base().typeNamePrefix('1').build()                                                 | 'typeNamePrefix'
        base().typeMappings(['': 'a.B']).build()                                           | 'typeMappings.'
        base().typeNameSuffix('x-').build()                                                | 'typeNameSuffix'
        base().interfaceTypes(['Ok', '1x']).build()                                        | 'interfaceTypes.1'
        base().mode(Mode.CLIENT).interfaceAccessors(InterfaceAccessors.BEAN).build()       | 'interfaceAccessors'
        base().interfaceTypes(['@open', '@']).build()                                      | 'interfaceTypes.1'
        base().interfaceTypes(['@@open']).build()                                          | 'interfaceTypes.0'
        base().contractNameTemplate('{Fieldd}Resolver').build()                            | 'contractNameTemplate'
        base().contractNameTemplate('1{Field}').build()                                    | 'contractNameTemplate'
        base().contractNameTemplate('').build()                                            | 'contractNameTemplate'
        base().typeMappings(['A.b.c': 'x.Y']).build()                                      | 'typeMappings.A.b.c'
        base().typeMappings([Date: 'not a class']).build()                                 | 'typeMappings.Date'
        base().includes([]).build()                                                        | 'includes'
        base().excludes(['  ']).build()                                                    | 'excludes.0'
        base().omissionFields(['Pet.*', 'Pet']).inputOmission(InputOmission.ARGUMENT_VALUE).build() | 'omissionFields.1'
        base().omissionFields(['*.1x']).inputOmission(InputOmission.ARGUMENT_VALUE).build() | 'omissionFields.0'
        base().omissionFields(['Pet.name']).build()                                        | 'omissionFields'
        base().inputOmission(InputOmission.ARGUMENT_VALUE).mode(Mode.CLIENT).build()       | 'inputOmission'
        base().clientStyle(ClientStyle.APOLLO_LEGACY).build()                              | 'clientStyle'
        base().kotlinSuspend(true).build()                                                 | 'kotlinSuspend'
        base().kotlinSuspend(true).language(Language.GROOVY).build()                       | 'kotlinSuspend'
        base().subscriptionReturnType('kotlinx.coroutines.flow.Flow').build()              | 'subscriptionReturnType'
        base().mode(Mode.CLIENT).language(Language.KOTLIN).build()                         | 'mode'
        base().dataLoaderParameters(['Book.author': 'authorLoader']).build()               | 'dataLoaderParameters.Book.author'
        base().dataLoaderParameters(['Book.author': 'authorLoader<Long>']).build()         | 'dataLoaderParameters.Book.author'
        base().dataLoaderParameters(['Book.author': 'class<Long, Author>']).build()        | 'dataLoaderParameters.Book.author'
        base().dataLoaderParameters(['Book': 'authorLoader<Long, Author>']).build()        | 'dataLoaderParameters.Book'
        base().dataLoaderParameters(['Book.author': 'authorLoader<Long, Author>']).mode(Mode.CLIENT).build() | 'dataLoaderParameters'
        base().dataLoaderParameters(['Book.author': 'authorLoader<Long, Author>']).generateBindingIndex(true).build() | 'dataLoaderParameters'
    }

    def "valid options of every language and a full set validate cleanly"() {
        expect:
        everything().toBuilder().generateInterface(false).generateClientClass(false).clientClass('').clientStyle(ClientStyle.DEFAULT).build().validate().empty
        base().language(Language.KOTLIN).kotlinSuspend(true).build().validate().empty
        base().language(Language.KOTLIN).subscriptionReturnType('kotlinx.coroutines.flow.Flow').build().validate().empty
        base().typeMappings([Date: 'java.time.LocalDate', 'Query.now': 'a.b.Now']).contractNameTemplate('{Operation}{Field}').build().validate().empty
        base().nullableAnnotation('').generatedAnnotation('').build().validate().empty
        base().inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(['*.*', 'A.b', '*.c', 'D.*']).build().validate().empty
    }

    def "validate reports every problem at once, and never throws for an invalid value"() {
        expect:
        Options.builder().language(Language.JAVA).kotlinSuspend(true).modelPackage('1').build().validate()*.optionName() ==
                ['packageName', 'modelPackage', 'kotlinSuspend']
    }

    def "a null type mapping key or value is rejected when the record is created"() {
        when:
        Options.builder().typeMappings(mapping).build()

        then:
        thrown(NullPointerException)

        where:
        mapping << [[(null): 'a.B'], [A: null]]
    }

    def "a null component is rejected when the record is created"() {
        when:
        Options.builder().packageName(null).build()

        then:
        thrown(NullPointerException)
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example')
    }

    static Options everything() {
        Options.builder().language(Language.KOTLIN).mode(Mode.SERVER).packageName('com.example.api').modelPackage('com.example.m')
                .resolverPackage('com.example.r').namesPackage('com.example.n').generatedAnnotation('jakarta.annotation.Generated')
                .modelStyle(ModelStyle.BEAN).modelFinality(ModelFinality.OPEN).interfaceTypes(['Node', 'Entity']).sealedAbstractTypes(SealedAbstractTypes.NEVER).inputOmission(InputOmission.ARGUMENT_VALUE)
                .omissionFields(['PetInput.*', '*.note']).typeNamePrefix('Gql').typeNameSuffix('Dto')
                .nullableAnnotation('io.micronaut.core.annotation.Nullable').rootContracts(RootContracts.NONE)
                .contractNameTemplate('{Operation}{Field}Contract').typeContractNameTemplate('{Type}{Field}Contract').kotlinSuspend(true)
                .subscriptionReturnType('kotlinx.coroutines.flow.Flow')
                .environmentParameter(true).throwsException(true).optionalForNullable(true)
                .dataFetcherResultFields(['Query.book', 'Book.reviews[]'])
                .directiveAnnotations([auth: 'com.example.Secured("{{role}}")']).contractAnnotations(['com.example.Audited'])
                .modelAnnotations(['@com.example.Documented(since = "1")']).modelInterfaces(['java.io.Serializable'])
                .typeContracts(TypeContracts.PER_FIELD).resolverFields(['Book.author', '@lazy']).parameterizedFieldResolvers(false)
                .interfaceContracts(true).beanConstructor(BeanConstructor.ALL_ARGS).inputStyle(InputStyle.BEAN)
                .interfaceAccessors(InterfaceAccessors.FLUENT)
                .openInterfaceTypes(['Node'])
                .typeMappings([Date: 'java.time.LocalDate', 'Query.now': 'java.time.Instant', 'DateTime': 'java.time.OffsetDateTime'])
                .typeMappingsFromDependencies(false)
                .identifierMappings(['Book.case': 'caseValue'])
                .nameConstants(NameConstants.TYPES).includes(['schema/**/*.graphqls']).excludes(['**/draft/**', '**/old.graphqls'])
                .commentsAsDescriptions(true).operationIncludes(['ops/**/*.graphql']).operationExcludes(['**/draft/**'])
                .generateInterface(true).generateClientClass(true).clientClass('BookApi').clientStyle(ClientStyle.APOLLO_LEGACY).clientInterface('BookClient').clientId('books').clientSchema('books-schema').build()
    }

    @TempDir Path schemaDirectory

    private GenerationResult generateWith(Options options) {
        Files.writeString(schemaDirectory.resolve('schema.graphqls'), 'type Query { pet: Pet } type Pet { name: String } input PetFilter { name: String }')
        GraphQLCodeGenerator.builder().withSchemaDirectory(schemaDirectory).withOutputDirectory(schemaDirectory.resolve('out'))
                .withOptions(options).build().generate()
    }

    private static Options.Builder modelInterfaceOptions(List<String> names) {
        Options.builder().packageName('com.example').modelInterfaces(names)
    }

    def "modelInterfaces is empty by default and is left out of the map form"() {
        expect:
        Options.builder().packageName('com.example').build().modelInterfaces() == []
        !Options.builder().packageName('com.example').build().toMap().keySet().any { it.startsWith('modelInterfaces') }
    }

    def "a modelInterfaces name that resolves to a class fails the generation with a message that starts with the option"() {
        when:
        def result = generateWith(modelInterfaceOptions(['java.lang.String']).build())

        then:
        result.hasErrors()
        result.files().isEmpty()
        result.diagnostics().find { it.isError() }.message().startsWith("modelInterfaces: 'java.lang.String' is a class")
    }

    def "a modelInterfaces entry that is empty or not a qualified name fails before any lookup"() {
        when:
        def messages = modelInterfaceOptions(names).build().validate()*.message()

        then:
        messages == [expected]

        where:
        names                                | expected
        ['java.io.Serializable', '']         | 'modelInterfaces: entry 2 is empty'
        ['java.io.Serializable', 'not valid'] | "modelInterfaces: 'not valid' is not a valid qualified name"
        ['Serializable']                     | "modelInterfaces: 'Serializable' is not a valid qualified name"
    }

    def "a name listed twice in modelInterfaces is an options error that names it"() {
        expect:
        modelInterfaceOptions(['java.io.Serializable', 'com.example.Marker', 'java.io.Serializable']).build().validate()*.message()
                == ["modelInterfaces: 'java.io.Serializable' is listed more than once"]
    }

    def "modelInterfaces needs the server mode"() {
        expect:
        modelInterfaceOptions(['java.io.Serializable']).mode(Mode.CLIENT).build().validate()*.message()
                .any { it.startsWith('modelInterfaces: ') && it.contains('mode SERVER') }
    }

    def "an interface of the JDK and a name that is not on the class path are added to every model"() {
        when:
        def result = generateWith(modelInterfaceOptions(['java.io.Serializable', 'com.example.Marker']).modelStyle(style).build())
        def sources = result.files().findAll { it.path().endsWith('Pet.java') || it.path().endsWith('PetFilter.java') }*.content()

        then:
        !result.hasErrors()
        sources.size() == 2
        sources.every { it.contains('Serializable') && it.contains('com.example.Marker') }

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "an interface whose simple name is lowercase is added to every model of every language"() {
        when:
        def result = generateWith(modelInterfaceOptions(['example.marker']).language(language).modelStyle(style).build())
        def sources = result.files().findAll { it.path().endsWith('Pet' + extension) || it.path().endsWith('PetFilter' + extension) }*.content()

        then:
        !result.hasErrors()
        sources.size() == 2
        sources.every { it.contains('marker') }

        where:
        language        | style            | extension
        Language.JAVA   | ModelStyle.RECORD | '.java'
        Language.JAVA   | ModelStyle.BEAN   | '.java'
        Language.KOTLIN | ModelStyle.RECORD | '.kt'
    }

    def "the canonical constructors before inputStyle, openInterfaceTypes and referenceDirectory are deprecated and give their defaults"() {
        given:
        def options = Options.builder().packageName('com.example').schemaMaxTokens(7).build()
        def count = Options.getRecordComponents().length
        def old = Options.getDeclaredConstructors().find { it.parameterCount == count - 10 &&
                it.parameterTypes.last() == ModelFinality && it.getAnnotation(Deprecated) }
        def withoutOpen = Options.getDeclaredConstructors().find { it.parameterCount == count - 8 &&
                it.parameterTypes.last() == InputStyle && it.getAnnotation(Deprecated) }
        def withoutReference = Options.getDeclaredConstructors().find { it.parameterCount == count - 7 &&
                it.parameterTypes.last() == List && it.getAnnotation(Deprecated) }

        expect:
        old != null
        old.newInstance(Options.getRecordComponents().take(count - 10).collect { options."${it.name}"() } as Object[]) == options
        withoutOpen != null
        withoutOpen.newInstance(Options.getRecordComponents().take(count - 8).collect { options."${it.name}"() } as Object[]) == options
        withoutReference != null
        withoutReference.newInstance(Options.getRecordComponents().take(count - 7).collect { options."${it.name}"() } as Object[]) == options
        options.referenceDirectory() == null
        !options.refresh()
    }

    def "the canonical constructor before dataLoaderParameters is deprecated and gives an empty map"() {
        given:
        def options = Options.builder().packageName('com.example').openInterfaceTypes(['Node']).build()
        def count = Options.getRecordComponents().length
        def old = Options.getDeclaredConstructors().find { it.parameterCount == count - 5 &&
                it.parameterTypes.last() == Boolean.TYPE && it.getAnnotation(Deprecated) }

        expect:
        old != null
        old.newInstance(Options.getRecordComponents().take(count - 5).collect { options."${it.name}"() } as Object[]) == options
        options.dataLoaderParameters().isEmpty()
    }

    def "the canonical constructor before scalarCompatibility is deprecated and gives NONE"() {
        given:
        def options = Options.builder().packageName('com.example').dataLoaderParameters(['Book.author': 'authorLoader<Long, Author>']).build()
        def count = Options.getRecordComponents().length
        def old = Options.getDeclaredConstructors().find { it.parameterCount == count - 4 &&
                it.parameterTypes.last() == Map && it.getAnnotation(Deprecated) }

        expect:
        old != null
        old.newInstance(Options.getRecordComponents().take(count - 4).collect { options."${it.name}"() } as Object[]) == options
        options.scalarCompatibility() == ScalarCompatibility.NONE
    }

    def "the canonical constructor before generateClientClass is deprecated and gives false and the empty name"() {
        given:
        def options = Options.builder().packageName('com.example').scalarCompatibility(ScalarCompatibility.GRAPHQL_JAVA_DATETIME).build()
        def count = Options.getRecordComponents().length
        def old = Options.getDeclaredConstructors().find { it.parameterCount == count - 3 &&
                it.parameterTypes.last() == ScalarCompatibility && it.getAnnotation(Deprecated) }

        expect:
        old != null
        old.newInstance(Options.getRecordComponents().take(count - 3).collect { options."${it.name}"() } as Object[]) == options
        !options.generateClientClass()
        options.clientClass() == ''
    }

    def "the canonical constructor before interfaceAccessors is deprecated and gives FOLLOW_MODEL_STYLE"() {
        given:
        def options = Options.builder().packageName('com.example').scalarCompatibility(ScalarCompatibility.GRAPHQL_JAVA_DATETIME).mode(Mode.CLIENT)
                .generateClientClass(true).clientClass('Orders').build()
        def count = Options.getRecordComponents().length
        def old = Options.getDeclaredConstructors().find { it.parameterCount == count - 1 &&
                it.parameterTypes.last() == String && it.getAnnotation(Deprecated) }

        expect:
        old != null
        old.newInstance(Options.getRecordComponents().take(count - 1).collect { options."${it.name}"() } as Object[]) == options
        options.interfaceAccessors() == InterfaceAccessors.FOLLOW_MODEL_STYLE
    }

    def "beanConstructor and inputStyle default to NONE and RECORD, are left out of the map form and round-trip when set"() {
        given:
        def options = Options.builder().packageName('com.example').modelStyle(ModelStyle.BEAN)
                .beanConstructor(BeanConstructor.ALL_ARGS).inputStyle(InputStyle.BEAN).build()

        expect:
        !Options.builder().packageName('com.example').build().toMap().keySet().any { it in ['beanConstructor', 'inputStyle'] }
        options.toMap().beanConstructor == 'ALL_ARGS'
        options.toMap().inputStyle == 'BEAN'
        Options.fromMap(options.toMap()).options() == options
        options.validate().empty
        options.toBuilder().build() == options
    }

    def "beanConstructor ALL_ARGS with the model style RECORD is an error that names both options"() {
        when:
        def found = Options.builder().packageName('com.example').beanConstructor(BeanConstructor.ALL_ARGS).build().validate()

        then:
        found*.optionName() == ['beanConstructor']
        found[0].code() == Diagnostic.INVALID_OPTION_COMBINATION
        found[0].message().contains('beanConstructor')
        found[0].message().contains('modelStyle BEAN')
        found[0].message().contains('RECORD')
    }

    def "the preset that makes the model style BEAN accepts beanConstructor ALL_ARGS"() {
        expect:
        Options.builder().packageName('com.example').compatibility(Compatibility.THIRD_PARTY_CODEGEN)
                .beanConstructor(BeanConstructor.ALL_ARGS).build().validate().empty
    }

    def "inputStyle does not depend on the model style"() {
        expect:
        Options.builder().packageName('com.example').inputStyle(InputStyle.BEAN).build().validate().empty
    }

    def "beanConstructor and inputStyle are server-only options"() {
        expect:
        Options.builder().packageName('com.example').mode(Mode.CLIENT).modelStyle(ModelStyle.BEAN)
                .beanConstructor(BeanConstructor.ALL_ARGS).build().validate()*.optionName() == ['beanConstructor']
        Options.builder().packageName('com.example').mode(Mode.CLIENT).inputStyle(InputStyle.BEAN).build().validate()*.optionName() ==
                ['inputStyle']
    }

    def "an option string with an unknown beanConstructor or inputStyle value is rejected"() {
        expect:
        Options.fromMap([beanConstructor: 'SOME']).diagnostics()*.optionName() == ['beanConstructor']
        Options.fromMap([inputStyle: 'SOME']).diagnostics()*.optionName() == ['inputStyle']
    }

    def "modelInterfaces round-trips through the map form"() {
        given:
        def options = modelInterfaceOptions(['java.io.Serializable', 'com.example.Marker']).build()

        expect:
        options.toMap()['modelInterfaces.size'] == '2'
        Options.fromMap(options.toMap()).options() == options
    }
}

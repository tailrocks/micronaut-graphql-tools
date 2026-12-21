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
package io.micronaut.graphql.tools.gradle

import io.micronaut.graphql.tools.codegen.ClientPackageLayout
import io.micronaut.graphql.tools.codegen.ClientStyle
import io.micronaut.graphql.tools.codegen.BeanConstructor
import io.micronaut.graphql.tools.codegen.Compatibility
import io.micronaut.graphql.tools.codegen.DeprecatedRequiredInputs
import io.micronaut.graphql.tools.codegen.DuplicateOperations
import io.micronaut.graphql.tools.codegen.DuplicateTypes
import io.micronaut.graphql.tools.codegen.InputOmission
import io.micronaut.graphql.tools.codegen.InputStyle
import io.micronaut.graphql.tools.codegen.InterfaceAccessors
import io.micronaut.graphql.tools.codegen.Language
import io.micronaut.graphql.tools.codegen.Mode
import io.micronaut.graphql.tools.codegen.ModelStyle
import io.micronaut.graphql.tools.codegen.NameConstants
import io.micronaut.graphql.tools.codegen.OperationPackages
import io.micronaut.graphql.tools.codegen.SealedAbstractTypes
import io.micronaut.graphql.tools.codegen.Options
import io.micronaut.graphql.tools.codegen.RootContracts
import io.micronaut.graphql.tools.codegen.TypeContracts
import io.micronaut.graphql.tools.codegen.ScalarCompatibility
import io.micronaut.graphql.tools.codegen.ScalarWireForm
import io.micronaut.graphql.tools.codegen.UnmappedScalars
import io.micronaut.graphql.tools.gradle.options.BeanConstructor as PluginBeanConstructor
import io.micronaut.graphql.tools.gradle.options.Compatibility as PluginCompatibility
import io.micronaut.graphql.tools.gradle.options.DuplicateTypes as PluginDuplicateTypes
import io.micronaut.graphql.tools.gradle.options.InputOmission as PluginInputOmission
import io.micronaut.graphql.tools.gradle.options.InputStyle as PluginInputStyle
import io.micronaut.graphql.tools.gradle.options.InterfaceAccessors as PluginInterfaceAccessors
import io.micronaut.graphql.tools.gradle.options.Language as PluginLanguage
import io.micronaut.graphql.tools.gradle.options.Mode as PluginMode
import io.micronaut.graphql.tools.gradle.options.ModelStyle as PluginModelStyle
import io.micronaut.graphql.tools.gradle.options.NameConstants as PluginNameConstants
import io.micronaut.graphql.tools.gradle.options.RootContracts as PluginRootContracts
import io.micronaut.graphql.tools.gradle.options.SealedAbstractTypes as PluginSealedAbstractTypes
import io.micronaut.graphql.tools.gradle.options.TypeContracts as PluginTypeContracts
import io.micronaut.graphql.tools.gradle.options.client.ClientPackageLayout as PluginClientPackageLayout
import io.micronaut.graphql.tools.gradle.options.client.ClientStyle as PluginClientStyle
import io.micronaut.graphql.tools.gradle.options.client.DeprecatedRequiredInputs as PluginDeprecatedRequiredInputs
import io.micronaut.graphql.tools.gradle.options.client.DuplicateOperations as PluginDuplicateOperations
import io.micronaut.graphql.tools.gradle.options.client.OperationPackages as PluginOperationPackages
import io.micronaut.graphql.tools.gradle.options.client.ScalarCompatibility as PluginScalarCompatibility
import io.micronaut.graphql.tools.gradle.options.client.ScalarWireForm as PluginScalarWireForm
import io.micronaut.graphql.tools.gradle.options.client.UnmappedScalars as PluginUnmappedScalars
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

import java.lang.reflect.Method

class CodegenSpecSpec extends Specification {

    /** The getters of the spec that are not options: the plugin's own paths and flags, and the name. */
    private static final Set<String> NOT_OPTIONS = ['Name', 'SchemaDirs', 'Enabled', 'PublishTypeMappings', 'OutputDirectory', 'ResourcesDirectory', 'Class', 'Scalars', 'Client'] as Set

    /** The options that the spec sets through a container instead of a property of the same name, with the group that sets each. */
    private static final Map<String, String> GROUPED = [scalarWireForms: 'scalars', scalarCodecs: 'scalars'].asImmutable()

    /** The options of client mode: the component of the Options record, and the path of its property in the client block. */
    private static final Map<String, String> CLIENT = [
            clientStyle: 'style', clientPackageLayout: 'packageLayout', operationPackages: 'operationPackages', typePackage: 'typePackage',
            fragmentPackage: 'fragmentPackage', clientInterface: 'interfaceName', clientId: 'id', clientSchema: 'schema',
            generateInterface: 'generateInterface', generateClientClass: 'generateClass', clientClass: 'className',
            duplicateOperations: 'duplicateOperations',
            deprecatedRequiredInputs: 'deprecatedRequiredInputs', unmappedScalars: 'unmappedScalars', scalarCompatibility: 'scalarCompatibility',
            operationIncludes: 'operations.includes', operationExcludes: 'operations.excludes'].asImmutable()

    /** The getters of the client block that are not options. */
    private static final Set<String> CLIENT_NOT_OPTIONS = ['Class', 'Operations'] as Set

    def "the spec has one property for each component of the Options record, and nothing else"() {
        given:
        def components = Options.recordComponents.collect { it.name } as Set
        def properties = optionGetters().collect { name(it) } as Set
        def clientProperties = (ClientSpec.methods.findAll { it.name.startsWith('get') && it.parameterCount == 0 &&
                !(it.name.substring(3) in CLIENT_NOT_OPTIONS) }.collect { it.name.substring(3).uncapitalize() } +
                OperationsSpec.methods.findAll { it.name.startsWith('get') && it.parameterCount == 0 && it.name != 'getClass' && it.name != 'getDirs' }
                        .collect { 'operations.' + it.name.substring(3).uncapitalize() }) as Set

        expect:
        (((components - GROUPED.keySet()) - CLIENT.keySet()) - properties) == [] as Set
        (properties - components) == [] as Set
        CLIENT.keySet().every { it in components && !(it in properties) }
        CLIENT.values() as Set == clientProperties
        GROUPED.keySet().every { it in components && !(it in properties) }
        GROUPED.values().every { group -> CodegenSpec.methods.any { it.name == 'get' + group.capitalize() } }
    }

    def "the reference directory and refresh are options, and a spec without them has neither key"() {
        given:
        def spec = newSpec()

        expect:
        !spec.toOptionMap().containsKey('referenceDirectory')
        !spec.toOptionMap().containsKey('refresh')

        when:
        spec.getReferenceDirectory().set('reviewed/graphql')
        spec.getRefresh().set(true)
        def result = Options.fromMap(spec.toOptionMap()).options()

        then:
        spec.toOptionMap()['referenceDirectory'] == 'reviewed/graphql'
        spec.toOptionMap()['refresh'] == 'true'
        result.referenceDirectory() == 'reviewed/graphql'
        result.refresh()
    }

    def "the scalar wire form of the plugin has the constants of the generator in the same order"() {
        expect:
        PluginScalarWireForm.enumConstants*.name() == ScalarWireForm.enumConstants*.name()
    }

    def "the scalar compatibility of the plugin has the constants of the generator in the same order"() {
        expect:
        PluginScalarCompatibility.enumConstants*.name() == ScalarCompatibility.enumConstants*.name()
    }

    def "scalarCompatibility is the wire profile of the date and time scalars of a client"() {
        given:
        def spec = newSpec()
        spec.packageName.set('com.example')
        spec.mode.set(PluginMode.CLIENT)
        spec.client.scalarCompatibility.set(PluginScalarCompatibility.GRAPHQL_JAVA_DATETIME)

        when:
        def result = Options.fromMap(spec.toOptionMap())

        then:
        result.diagnostics().empty
        result.options().scalarCompatibility() == ScalarCompatibility.GRAPHQL_JAVA_DATETIME
        spec.toOptionMap().scalarCompatibility == 'GRAPHQL_JAVA_DATETIME'
        spec.client.setPaths() == ['client.scalarCompatibility']
    }

    def "the type of each property is the string form of the component, and the plugin enum of an enum component"() {
        expect:
        Options.recordComponents.every { component ->
            def getter = clientGetter(component.name) ?: optionGetters().find { name(it) == component.name }
            if (getter == null) {
                return component.name in GROUPED.keySet()
            }
            def type = component.type
            if (List.isAssignableFrom(type)) {
                ListProperty.isAssignableFrom(getter.returnType)
            } else if (Map.isAssignableFrom(type)) {
                component.name in GROUPED.keySet() || MapProperty.isAssignableFrom(getter.returnType)
            } else {
                Property.isAssignableFrom(getter.returnType) && getter.genericReturnType.actualTypeArguments[0] ==
                        (type == boolean ? Boolean : type == Integer ? Integer : type.enum ? pluginEnum(type) : String)
            }
        }
    }

    def "each enum option of the generator has a plugin enum with the same constants in the same order"() {
        given:
        def enumComponents = Options.recordComponents.findAll { it.type.enum }

        expect:
        !enumComponents.empty
        enumComponents.every { component ->
            def mirror = pluginEnum(component.type)
            mirror.enum && mirror.enumConstants*.name() == component.type.enumConstants*.name()
        }
    }

    def "the string form of a plugin enum is the constant name that the generator reads"() {
        expect:
        Options.recordComponents.findAll { it.type.enum }.every { component ->
            def spec = newSpec()
            pluginEnum(component.type).enumConstants.every { constant ->
                property(spec, component.name).set(constant)
                Options.fromMap(spec.toOptionMap() + [packageName: 'com.example']).options()."${component.name}"() ==
                        component.type.valueOf(constant.name())
            }
        }
    }

    def "the preset is the string form that gives the preset defaults, and an explicit value wins"() {
        given:
        def spec = newSpec()
        spec.compatibility.set(PluginCompatibility.THIRD_PARTY_CODEGEN)
        spec.packageName.set('com.example')

        expect:
        Options.fromMap(spec.toOptionMap()).options() == Options.builder().packageName('com.example')
                .compatibility(Compatibility.THIRD_PARTY_CODEGEN).build()
        Options.fromMap(spec.toOptionMap()).options().modelStyle() == ModelStyle.BEAN

        when:
        spec.throwsException.set(false)

        then:
        !Options.fromMap(spec.toOptionMap()).options().throwsException()
        Options.fromMap(spec.toOptionMap()).options().environmentParameter()
    }

    def "an empty spec contributes no option"() {
        expect:
        newSpec().toOptionMap().isEmpty()
    }

    def "a fully set spec reads back as the equal Options record"() {
        given:
        def spec = newSpec()
        spec.language.set(PluginLanguage.KOTLIN)
        spec.compatibility.set(PluginCompatibility.THIRD_PARTY_CODEGEN)
        spec.mode.set(PluginMode.SERVER)
        spec.packageName.set('com.example')
        spec.modelPackage.set('com.example.m')
        spec.resolverPackage.set('com.example.r')
        spec.namesPackage.set('com.example.n')
        spec.generatedAnnotation.set('com.example.Gen')
        spec.modelStyle.set(PluginModelStyle.BEAN)
        spec.interfaceTypes.set(['Node', 'Entity'])
        spec.interfaceAccessors.set(PluginInterfaceAccessors.FLUENT)
        spec.openInterfaceTypes.set(['Node'])
        spec.sealedAbstractTypes.set(PluginSealedAbstractTypes.NEVER)
        spec.inputOmission.set(PluginInputOmission.ARGUMENT_VALUE)
        spec.omissionFields.set(['Pet.*', '*.note'])
        spec.typeNamePrefix.set('Pre')
        spec.typeNameSuffix.set('Suf')
        spec.nullableAnnotation.set('com.example.Nullable')
        spec.rootContracts.set(PluginRootContracts.NONE)
        spec.contractNameTemplate.set('{Field}Contract')
        spec.typeContractNameTemplate.set('{Type}Contract')
        spec.kotlinSuspend.set(true)
        spec.subscriptionReturnType.set('kotlinx.coroutines.flow.Flow')
        spec.resolverReturnType.set('java.util.concurrent.CompletableFuture')
        spec.asyncResolverFields.set(['Query'])
        spec.environmentParameter.set(true)
        spec.throwsException.set(true)
        spec.optionalForNullable.set(true)
        spec.dataFetcherResultFields.set(['Query.book', 'Book.reviews[]'])
        spec.directiveAnnotations.set([auth: 'com.example.Secured("{{role}}")'])
        spec.identifierMappings.set(['Book.case': 'caseValue'])
        spec.dataLoaderParameters.set(['Book.author': 'authorLoader<Long, Author>'])
        spec.contractAnnotations.set(['com.example.Audited'])
        spec.modelAnnotations.set(['com.example.Documented'])
        spec.modelInterfaces.set(['java.io.Serializable'])
        spec.typeContracts.set(PluginTypeContracts.PER_FIELD)
        spec.resolverFields.set(['Book.author', '@lazy'])
        spec.parameterizedFieldResolvers.set(false)
        spec.interfaceContracts.set(true)
        spec.typeMappings.set(['Book.price': 'java.math.BigDecimal'])
        spec.scalars.register('DateTime') { it.type.set('java.time.Instant'); it.wireForm.set(PluginScalarWireForm.EPOCH_SECONDS) }
        spec.scalars.register('Url') { it.type.set('java.net.URI'); it.codec.set('com.example.UrlCodec') }
        spec.nameConstants.set(PluginNameConstants.TYPES)
        spec.includes.set(['**/*.graphqls'])
        spec.excludes.set(['**/internal/**'])
        spec.commentsAsDescriptions.set(true)
        spec.typeMappingsFromDependencies.set(false)
        spec.generateBindingIndex.set(true)
        spec.warningsAsErrors.set(true)
        spec.beanConstructor.set(PluginBeanConstructor.ALL_ARGS)
        spec.inputStyle.set(PluginInputStyle.BEAN)
        spec.client.operations.includes.set(['ops/**/*.graphql'])
        spec.client.operations.excludes.set(['**/draft/**'])
        spec.client.generateInterface.set(true)
        spec.client.generateClass.set(true)
        spec.client.className.set('BookApi')
        spec.client.style.set(PluginClientStyle.APOLLO_LEGACY)
        spec.client.packageLayout.set(PluginClientPackageLayout.SPLIT)
        spec.client.operationPackages.set(PluginOperationPackages.SOURCE)
        spec.client.typePackage.set('example.types')
        spec.client.fragmentPackage.set('example.parts')
        spec.client.interfaceName.set('BookClient')
        spec.client.id.set('books')
        spec.client.schema.set('books-schema')
        spec.duplicateTypes.set(PluginDuplicateTypes.MERGE)
        spec.schemaMaxTokens.set(250000)
        spec.client.duplicateOperations.set(PluginDuplicateOperations.DEDUPLICATE)
        spec.client.deprecatedRequiredInputs.set(PluginDeprecatedRequiredInputs.ALLOW)

        when:
        def result = Options.fromMap(spec.toOptionMap())

        then:
        result.diagnostics().empty
        result.options() == Options.builder()
                .language(Language.KOTLIN).compatibility(Compatibility.THIRD_PARTY_CODEGEN).mode(Mode.SERVER).packageName('com.example').modelPackage('com.example.m')
                .resolverPackage('com.example.r').namesPackage('com.example.n').generatedAnnotation('com.example.Gen')
                .modelStyle(ModelStyle.BEAN).interfaceTypes(['Node', 'Entity']).interfaceAccessors(InterfaceAccessors.FLUENT).openInterfaceTypes(['Node']).sealedAbstractTypes(SealedAbstractTypes.NEVER).inputOmission(InputOmission.ARGUMENT_VALUE)
                .omissionFields(['Pet.*', '*.note']).typeNamePrefix('Pre')
                .typeNameSuffix('Suf').nullableAnnotation('com.example.Nullable').rootContracts(RootContracts.NONE)
                .contractNameTemplate('{Field}Contract').typeContractNameTemplate('{Type}Contract').kotlinSuspend(true)
                .subscriptionReturnType('kotlinx.coroutines.flow.Flow')
                .resolverReturnType('java.util.concurrent.CompletableFuture').asyncResolverFields(['Query'])
                .environmentParameter(true).throwsException(true).optionalForNullable(true)
                .dataFetcherResultFields(['Query.book', 'Book.reviews[]'])
                .directiveAnnotations([auth: 'com.example.Secured("{{role}}")']).identifierMappings(['Book.case': 'caseValue'])
                .dataLoaderParameters(['Book.author': 'authorLoader<Long, Author>'])
                .contractAnnotations(['com.example.Audited'])
                .modelAnnotations(['com.example.Documented']).modelInterfaces(['java.io.Serializable'])
                .typeContracts(TypeContracts.PER_FIELD).resolverFields(['Book.author', '@lazy']).parameterizedFieldResolvers(false)
                .interfaceContracts(true)
                .typeMappings(['Book.price': 'java.math.BigDecimal', DateTime: 'java.time.Instant', Url: 'java.net.URI'])
                .scalarWireForms([DateTime: 'EPOCH_SECONDS']).scalarCodecs([Url: 'com.example.UrlCodec']).nameConstants(NameConstants.TYPES)
                .includes(['**/*.graphqls']).excludes(['**/internal/**']).commentsAsDescriptions(true)
                .operationIncludes(['ops/**/*.graphql']).operationExcludes(['**/draft/**'])
                .typeMappingsFromDependencies(false)
                .generateBindingIndex(true).warningsAsErrors(true).beanConstructor(BeanConstructor.ALL_ARGS).inputStyle(InputStyle.BEAN)
                .generateInterface(true).generateClientClass(true).clientClass('BookApi').clientStyle(ClientStyle.APOLLO_LEGACY).clientPackageLayout(ClientPackageLayout.SPLIT)
                .operationPackages(OperationPackages.SOURCE).typePackage('example.types').fragmentPackage('example.parts').clientInterface('BookClient').clientId('books').clientSchema('books-schema')
                .duplicateTypes(DuplicateTypes.MERGE).duplicateOperations(DuplicateOperations.DEDUPLICATE)
                .deprecatedRequiredInputs(DeprecatedRequiredInputs.ALLOW).schemaMaxTokens(250000).build()
    }

    def "a scalar wireForm is the wire form of the custom scalars of a client"() {
        given:
        def spec = newSpec()
        spec.packageName.set('com.example')
        spec.mode.set(PluginMode.CLIENT)
        spec.scalars.register('Big') { it.wireForm.set(PluginScalarWireForm.STRING) }
        spec.scalars.register('Moment') { it.wireForm.set(PluginScalarWireForm.EPOCH_SECONDS) }

        when:
        def result = Options.fromMap(spec.toOptionMap())

        then:
        result.diagnostics().empty
        result.options().scalarWireForms() == [Big: 'STRING', Moment: 'EPOCH_SECONDS']
    }

    def "unmappedScalars and a scalar codec are the unmapped scalar rule and the codec classes of a client"() {
        given:
        def spec = newSpec()
        spec.packageName.set('com.example')
        spec.mode.set(PluginMode.CLIENT)
        spec.client.unmappedScalars.set(PluginUnmappedScalars.OBJECT)
        spec.scalars.register('Color') { it.codec.set('com.example.ColorCodec') }

        when:
        def result = Options.fromMap(spec.toOptionMap())

        then:
        result.diagnostics().empty
        result.options().unmappedScalars() == UnmappedScalars.OBJECT
        result.options().scalarCodecs() == [Color: 'com.example.ColorCodec']
    }

    def "the container form of a scalar is the same option map as the flat form, so the cache key does not move"() {
        given:
        def container = newSpec()
        container.packageName.set('com.example')
        container.mode.set(PluginMode.CLIENT)
        container.typeMappings.put('Book.price', 'java.math.BigDecimal')
        container.scalars.register('Big') {
            it.type.set('java.lang.Long')
            it.wireForm.set(PluginScalarWireForm.STRING)
        }
        container.scalars.register('Money') {
            it.type.set('example.Money')
            it.codec.set('example.MoneyCodec')
        }
        container.scalars.register('Moment') { it.wireForm.set(PluginScalarWireForm.EPOCH_MILLIS) }
        def expected = [
                packageName: 'com.example', mode: 'CLIENT',
                'typeMappings.Book.price': 'java.math.BigDecimal',
                'typeMappings.Big': 'java.lang.Long', 'scalarWireForms.Big': 'STRING',
                'typeMappings.Money': 'example.Money', 'scalarCodecs.Money': 'example.MoneyCodec',
                'scalarWireForms.Moment': 'EPOCH_MILLIS']

        expect:
        container.toOptionMap() == expected
        container.toOptionMap().keySet() as List == expected.keySet().sort() as List
        Options.fromMap(container.toOptionMap()).diagnostics().empty
    }

    def "the client block flattens to the option map that the flat properties gave, so the cache key does not move"() {
        given:
        def spec = newSpec()
        spec.packageName.set('example.legacy')
        spec.mode.set(PluginMode.CLIENT)
        spec.client {
            it.style.set(PluginClientStyle.APOLLO_LEGACY)
            it.packageLayout.set(PluginClientPackageLayout.SPLIT)
            it.operationPackages.set(PluginOperationPackages.SOURCE)
            it.typePackage.set('example.t')
            it.fragmentPackage.set('example.f')
            it.interfaceName.set('LegacyClient')
            it.id.set('legacy')
            it.schema.set('server')
            it.generateInterface.set(true)
            it.generateClass.set(true)
            it.className.set('LegacyOperations')
            it.duplicateOperations.set(PluginDuplicateOperations.DEDUPLICATE)
            it.deprecatedRequiredInputs.set(PluginDeprecatedRequiredInputs.ALLOW)
            it.unmappedScalars.set(PluginUnmappedScalars.OBJECT)
            it.scalarCompatibility.set(PluginScalarCompatibility.GRAPHQL_JAVA_DATETIME)
            it.operations {
                it.dirs.from('ops')
                it.includes.add('**/*.gql')
                it.excludes.add('**/draft/**')
            }
        }

        expect:
        spec.toOptionMap() == [
                packageName: 'example.legacy', mode: 'CLIENT', clientStyle: 'APOLLO_LEGACY', clientPackageLayout: 'SPLIT',
                operationPackages: 'SOURCE', typePackage: 'example.t', fragmentPackage: 'example.f', clientInterface: 'LegacyClient',
                clientId: 'legacy', clientSchema: 'server', generateInterface: 'true', generateClientClass: 'true', clientClass: 'LegacyOperations', duplicateOperations: 'DEDUPLICATE',
                deprecatedRequiredInputs: 'ALLOW', unmappedScalars: 'OBJECT', scalarCompatibility: 'GRAPHQL_JAVA_DATETIME', 'operationIncludes.size': '1', 'operationIncludes.0': '**/*.gql',
                'operationExcludes.size': '1', 'operationExcludes.0': '**/draft/**']
        spec.toOptionMap().keySet() as List == spec.toOptionMap().keySet().sort() as List
        spec.client.setPaths() == ['client.style', 'client.packageLayout', 'client.operationPackages', 'client.typePackage',
                'client.fragmentPackage', 'client.interfaceName', 'client.id', 'client.schema', 'client.generateInterface',
                'client.generateClass', 'client.className', 'client.duplicateOperations', 'client.deprecatedRequiredInputs', 'client.unmappedScalars', 'client.scalarCompatibility', 'client.operations.includes',
                'client.operations.excludes', 'client.operations.dirs']
        Options.fromMap(spec.toOptionMap()).diagnostics().empty
    }

    def "an untouched client block sets no path and no option"() {
        expect:
        newSpec().client.setPaths() == []
        newSpec().toOptionMap().isEmpty()
    }

    def "typeMappings keeps field coordinates and the classes of types, which the option map carries unchanged"() {
        given:
        def spec = newSpec()
        spec.typeMappings.put('Book.price', 'java.math.BigDecimal')
        spec.typeMappings.put('Pet', 'example.Pet')

        expect:
        spec.toOptionMap() == ['typeMappings.Book.price': 'java.math.BigDecimal', 'typeMappings.Pet': 'example.Pet']
    }

    def "an empty list option is the default of the generator"() {
        given:
        def spec = newSpec()
        spec.packageName.set('com.example')
        spec.includes.set([])

        expect:
        !spec.toOptionMap().keySet().any { it.startsWith('includes') }
        Options.fromMap(spec.toOptionMap()).options().includes() == Options.DEFAULT_INCLUDES
    }

    def "the convention of every option is the default of the generator"() {
        given:
        def spec = newSpec()
        def defaults = Options.builder().build()

        expect:
        conventionComponents().every { name ->
            effective(property(spec, name)) == effective(defaults."$name"())
        }
        !spec.packageName.present
        defaults.packageName() == ''
        spec.mode.get() == PluginMode.SERVER
        spec.includes.get() == Options.DEFAULT_INCLUDES
        spec.client.unmappedScalars.get() == PluginUnmappedScalars.ERROR
        spec.client.scalarCompatibility.get() == PluginScalarCompatibility.NONE
    }

    def "the conventions of the options that depend on a preset or on the mode follow them"() {
        expect:
        Compatibility.values().every { compatibility ->
            [Mode.SERVER, Mode.CLIENT].every { mode ->
                def spec = newSpec()
                spec.compatibility.set(PluginCompatibility.valueOf(compatibility.name()))
                spec.mode.set(PluginMode.valueOf(mode.name()))
                def defaults = Options.builder().compatibility(compatibility).mode(mode).build()
                conventionComponents().every { name -> effective(property(spec, name)) == effective(defaults."$name"()) }
            }
        }
    }

    def "the nullable annotation convention follows the language, the declaration annotation of Micronaut for Groovy"() {
        expect:
        [Language.JAVA, Language.KOTLIN, Language.GROOVY].every { language ->
            def spec = newSpec()
            spec.language.set(PluginLanguage.valueOf(language.name()))
            def defaults = Options.builder().language(language).build()
            spec.nullableAnnotation.get() == defaults.nullableAnnotation() && !spec.toOptionMap().containsKey('nullableAnnotation')
        }
        newSpec().tap { language.set(PluginLanguage.GROOVY) }.nullableAnnotation.get() == 'io.micronaut.core.annotation.Nullable'
    }

    def "an explicit JSpecify annotation on a Groovy spec is sent, as it is not the Groovy default"() {
        given:
        def spec = newSpec()
        spec.language.set(PluginLanguage.GROOVY)
        spec.nullableAnnotation.set('org.jspecify.annotations.Nullable')

        expect:
        spec.toOptionMap() == [language: 'GROOVY', nullableAnnotation: 'org.jspecify.annotations.Nullable']
    }

    def "an explicit value wins over the convention that the preset gives, and the option map sends it"() {
        given:
        def spec = newSpec()
        spec.compatibility.set(PluginCompatibility.THIRD_PARTY_CODEGEN)
        spec.modelStyle.set(PluginModelStyle.RECORD)
        spec.resolverReturnType.set('PLAIN')

        expect:
        spec.modelStyle.get() == PluginModelStyle.RECORD
        spec.throwsException.get()
        spec.toOptionMap() == [compatibility: 'THIRD_PARTY_CODEGEN', modelStyle: 'RECORD', resolverReturnType: 'PLAIN']
    }

    def "the client preset gives the five client options their values, and the option map sends only the preset"() {
        given:
        def spec = newSpec()
        spec.mode.set(PluginMode.CLIENT)
        spec.compatibility.set(PluginCompatibility.GENERATED_TYPES_CLIENT)

        expect:
        spec.client.style.get() == PluginClientStyle.APOLLO_LEGACY
        spec.client.packageLayout.get() == PluginClientPackageLayout.SPLIT
        spec.client.operationPackages.get() == PluginOperationPackages.SOURCE
        spec.client.unmappedScalars.get() == PluginUnmappedScalars.OBJECT
        spec.client.deprecatedRequiredInputs.get() == PluginDeprecatedRequiredInputs.ALLOW
        spec.toOptionMap() == [compatibility: 'GENERATED_TYPES_CLIENT', mode: 'CLIENT']
        Options.fromMap(spec.toOptionMap() + [packageName: 'example']).options().clientStyle() == ClientStyle.APOLLO_LEGACY
    }

    def "an explicit client option wins over the client preset, also with the value that is its own default, and the option map sends it"() {
        given:
        def spec = newSpec()
        spec.mode.set(PluginMode.CLIENT)
        spec.compatibility.set(PluginCompatibility.GENERATED_TYPES_CLIENT)
        spec.client.style.set(PluginClientStyle.DEFAULT)
        spec.client.unmappedScalars.set(PluginUnmappedScalars.ERROR)
        spec.client.packageLayout.set(PluginClientPackageLayout.SPLIT)

        expect:
        spec.client.style.get() == PluginClientStyle.DEFAULT
        spec.client.operationPackages.get() == PluginOperationPackages.SOURCE
        spec.toOptionMap() == [compatibility: 'GENERATED_TYPES_CLIENT', mode: 'CLIENT', clientStyle: 'DEFAULT', unmappedScalars: 'ERROR']
        def options = Options.fromMap(spec.toOptionMap() + [packageName: 'example']).options()
        options.clientStyle() == ClientStyle.DEFAULT
        options.unmappedScalars() == UnmappedScalars.ERROR
        options.deprecatedRequiredInputs() == DeprecatedRequiredInputs.ALLOW
    }

    def "a value equal to its convention is not sent, so the option map and the cache key are the ones of a spec that sets nothing"() {
        given:
        def spec = newSpec()
        spec.language.set(PluginLanguage.JAVA)
        spec.mode.set(PluginMode.SERVER)
        spec.compatibility.set(PluginCompatibility.NONE)
        spec.modelStyle.set(PluginModelStyle.RECORD)
        spec.includes.set(Options.DEFAULT_INCLUDES)
        spec.nameConstants.set(PluginNameConstants.FIELDS)
        spec.throwsException.set(false)
        spec.client.operations.includes.set(Options.DEFAULT_OPERATION_INCLUDES)
        spec.client.interfaceName.set('Client')

        expect:
        spec.toOptionMap().isEmpty()
    }

    def "a list that is added to starts from nothing, as before the conventions"() {
        given:
        def spec = newSpec()
        spec.includes.add('**/*.gql')

        expect:
        spec.includes.get() == ['**/*.gql']
        spec.toOptionMap() == ['includes.size': '1', 'includes.0': '**/*.gql']
    }

    def "the default includes are the ones of the generator"() {
        expect:
        CodegenSpec.DEFAULT_INCLUDES == Options.DEFAULT_INCLUDES
    }

    private static Set<String> conventionComponents() {
        (Options.recordComponents*.name as Set) - (GROUPED.keySet() + ['packageName', 'typeMappings', 'directiveAnnotations', 'identifierMappings', 'schemaMaxTokens', 'referenceDirectory', 'dataLoaderParameters'])
    }

    private static Object effective(Object value) {
        value instanceof Provider ? effective(value.get()) : value instanceof Enum ? value.name() : value
    }

    private static Class<?> pluginEnum(Class<?> generatorEnum) {
        ['io.micronaut.graphql.tools.gradle.options.', 'io.micronaut.graphql.tools.gradle.options.client.'].findResult {
            try { Class.forName(it + generatorEnum.simpleName) } catch (ClassNotFoundException ignored) { null }
        } ?: { throw new AssertionError("No plugin enum mirrors ${generatorEnum.name}") }()
    }

    private static Method clientGetter(String component) {
        def path = CLIENT[component]
        path == null ? null : (path.contains('.') ? OperationsSpec : ClientSpec).methods.find {
            it.name == 'get' + path.substring(path.lastIndexOf('.') + 1).capitalize()
        }
    }

    private static Object property(CodegenSpec spec, String component) {
        def path = CLIENT[component]
        path == null ? spec."$component" : path.split('\\.').inject(spec.client) { owner, part -> owner."$part" }
    }

    private static CodegenSpec newSpec() {
        ProjectBuilder.builder().build().objects.newInstance(CodegenSpec, 'main')
    }

    private static List<Method> optionGetters() {
        CodegenSpec.methods.findAll { it.name.startsWith('get') && it.parameterCount == 0 && !(name(it).capitalize() in NOT_OPTIONS) }
    }

    private static String name(Method getter) {
        getter.name.substring(3).uncapitalize()
    }
}

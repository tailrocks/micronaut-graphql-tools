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

/**
 * The client preset of the {@code compatibility} option, {@code GENERATED_TYPES_CLIENT}: it gives the defaults of five client options,
 * and an option that is set explicitly wins.
 */
class ClientPresetSpec extends Specification {

    def "the preset sets the five client options and nothing else"() {
        given:
        def options = preset().build()
        def defaults = base().mode(Mode.CLIENT).build()

        expect:
        options.clientStyle() == ClientStyle.APOLLO_LEGACY
        options.clientPackageLayout() == ClientPackageLayout.SPLIT
        options.operationPackages() == OperationPackages.SOURCE
        options.unmappedScalars() == UnmappedScalars.OBJECT
        options.deprecatedRequiredInputs() == DeprecatedRequiredInputs.ALLOW
        options.toBuilder().compatibility(Compatibility.NONE).clientStyle(ClientStyle.DEFAULT).clientPackageLayout(ClientPackageLayout.FLAT)
                .operationPackages(OperationPackages.MODEL).unmappedScalars(UnmappedScalars.ERROR)
                .deprecatedRequiredInputs(DeprecatedRequiredInputs.ERROR).build() == defaults
        options.validate().empty
    }

    def "without the preset the five options have their own defaults"() {
        given:
        def options = base().build()

        expect:
        options.clientStyle() == ClientStyle.DEFAULT
        options.clientPackageLayout() == ClientPackageLayout.FLAT
        options.operationPackages() == OperationPackages.MODEL
        options.unmappedScalars() == UnmappedScalars.ERROR
        options.deprecatedRequiredInputs() == DeprecatedRequiredInputs.ERROR
    }

    def "an option that is set explicitly overrides the preset, in any order, also with the value that is its own default"() {
        expect:
        def built = options.build()
        [built.clientStyle(), built.clientPackageLayout(), built.operationPackages(), built.unmappedScalars(), built.deprecatedRequiredInputs()] == expected

        where:
        options | expected
        preset().clientStyle(ClientStyle.DEFAULT) |
                [ClientStyle.DEFAULT, ClientPackageLayout.SPLIT, OperationPackages.SOURCE, UnmappedScalars.OBJECT, DeprecatedRequiredInputs.ALLOW]
        preset().clientPackageLayout(ClientPackageLayout.FLAT) |
                [ClientStyle.APOLLO_LEGACY, ClientPackageLayout.FLAT, OperationPackages.SOURCE, UnmappedScalars.OBJECT, DeprecatedRequiredInputs.ALLOW]
        preset().operationPackages(OperationPackages.MODEL) |
                [ClientStyle.APOLLO_LEGACY, ClientPackageLayout.SPLIT, OperationPackages.MODEL, UnmappedScalars.OBJECT, DeprecatedRequiredInputs.ALLOW]
        preset().unmappedScalars(UnmappedScalars.ERROR) |
                [ClientStyle.APOLLO_LEGACY, ClientPackageLayout.SPLIT, OperationPackages.SOURCE, UnmappedScalars.ERROR, DeprecatedRequiredInputs.ALLOW]
        preset().deprecatedRequiredInputs(DeprecatedRequiredInputs.ERROR) |
                [ClientStyle.APOLLO_LEGACY, ClientPackageLayout.SPLIT, OperationPackages.SOURCE, UnmappedScalars.OBJECT, DeprecatedRequiredInputs.ERROR]
        // set before the preset
        Options.builder().packageName('example').mode(Mode.CLIENT).unmappedScalars(UnmappedScalars.ERROR)
                .compatibility(Compatibility.GENERATED_TYPES_CLIENT) |
                [ClientStyle.APOLLO_LEGACY, ClientPackageLayout.SPLIT, OperationPackages.SOURCE, UnmappedScalars.ERROR, DeprecatedRequiredInputs.ALLOW]
    }

    def "the string form of the preset lists the compatibility and an override, and round-trips"() {
        expect:
        preset().build().toMap() == [compatibility: 'GENERATED_TYPES_CLIENT', mode: 'CLIENT', packageName: 'example']
        preset().clientStyle(ClientStyle.DEFAULT).build().toMap() ==
                [clientStyle: 'DEFAULT', compatibility: 'GENERATED_TYPES_CLIENT', mode: 'CLIENT', packageName: 'example']
        [preset().build(), preset().clientStyle(ClientStyle.DEFAULT).unmappedScalars(UnmappedScalars.ERROR).build()].every {
            Options.fromMap(it.toMap()).options() == it && Options.fromMap(it.toMap()).diagnostics().empty
        }
    }

    def "the preset is read from its string form, and an explicit value wins"() {
        when:
        def result = Options.fromMap([packageName: 'example', mode: 'CLIENT', compatibility: 'GENERATED_TYPES_CLIENT', unmappedScalars: 'ERROR'])

        then:
        result.diagnostics().empty
        result.options() == preset().unmappedScalars(UnmappedScalars.ERROR).build()
    }

    def "the preset needs mode CLIENT and the server preset needs mode SERVER"() {
        when:
        def server = base().compatibility(Compatibility.GENERATED_TYPES_CLIENT).build().validate()
        def client = base().mode(Mode.CLIENT).compatibility(Compatibility.THIRD_PARTY_CODEGEN).build().validate()

        then:
        server.any { it.optionName() == 'compatibility' && it.code() == Diagnostic.INVALID_OPTION_COMBINATION }
        server.find { it.optionName() == 'compatibility' }.message().contains('needs mode CLIENT')
        client*.optionName() == ['compatibility']
        client[0].message().contains('needs mode SERVER')
    }

    private static Options.Builder base() {
        Options.builder().packageName('example')
    }

    private static Options.Builder preset() {
        base().mode(Mode.CLIENT).compatibility(Compatibility.GENERATED_TYPES_CLIENT)
    }
}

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

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import spock.lang.Shared
import spock.lang.Specification

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/** The shared rules (reflection, Jackson, public API) run over this module in `ArchitectureRulesSpec` of the library. This module adds the rules of a test kit. */
class KitArchitectureSpec extends Specification {

    static final String ROOT = 'io.micronaut.graphql.tools.client.testing'

    @Shared JavaClasses classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT)

    void "the module is found"() {
        expect:
        classes.contain("${ROOT}.GraphQLStubServer")
        classes.contain("${ROOT}.junit.GraphQLStubExtension")
    }

    void "only the junit package depends on JUnit, and no class depends on Spock"() {
        expect:
        noClasses().that().resideOutsideOfPackage("${ROOT}.junit..")
                .should().dependOnClassesThat(resideInAPackage('org.junit..'))
                .because('JUnit is a compile-only dependency of the extension: a Spock-only class path must never load it')
                .check(classes)
        noClasses().should().dependOnClassesThat(resideInAPackage('spock..')).check(classes)
    }

    void "no class depends on the client, a server or a GraphQL engine"() {
        expect:
        noClasses().should().dependOnClassesThat(resideInAnyPackage(
                'io.micronaut.graphql.tools.client', 'io.micronaut.graphql.tools.client.annotation..',
                'io.micronaut.graphql.tools.client.exceptions..', 'io.micronaut.graphql.tools.client.internal..',
                'io.micronaut.http.server..', 'io.netty..', 'graphql..'))
                .because('the kit is built on the JDK and the JSON tree API of Micronaut, and the client reaches it only through the build of the tests that use both')
                .check(classes)
    }

    void "no class reflects"() {
        expect:
        noClasses().should().dependOnClassesThat(resideInAnyPackage('java.lang.reflect..', 'java.lang.invoke..')).check(classes)
    }
}

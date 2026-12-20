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

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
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
        classes.contain("${ROOT}.GraphQLFixtures")
        classes.contain("${ROOT}.WireAssertions")
    }

    void "only the junit package depends on JUnit, and no class depends on Spock"() {
        expect:
        noClasses().that().resideOutsideOfPackage("${ROOT}.junit..")
                .should().dependOnClassesThat(resideInAPackage('org.junit..'))
                .because('JUnit is a compile-only dependency of the extension: a Spock-only class path must never load it')
                .check(classes)
        noClasses().should().dependOnClassesThat(resideInAPackage('spock..')).check(classes)
    }

    static final String CLIENT_ROOT = 'io.micronaut.graphql.tools.client'

    /** The client: its root package and every package below it, except the kit itself, which is a sub-package of the client root. */
    static final DescribedPredicate<JavaClass> CLIENT = new DescribedPredicate<JavaClass>("classes of the client below ${CLIENT_ROOT}, the kit excluded") {
        @Override
        boolean test(JavaClass input) {
            inPackageOrBelow(input.packageName, CLIENT_ROOT) && !inPackageOrBelow(input.packageName, ROOT)
        }
    }

    static boolean inPackageOrBelow(String packageName, String root) {
        packageName == root || packageName.startsWith(root + '.')
    }

    /** The two classes whose signatures take an operation descriptor of the client, with the classes nested in them. */
    static final String CLIENT_USERS = ROOT.replace('.', '\\.') + '\\.(GraphQLFixtures|WireAssertions)(\\$.*)?'

    void "only the fixtures and the wire assertions depend on the client"() {
        expect:
        noClasses().that().haveNameNotMatching(CLIENT_USERS)
                .should().dependOnClassesThat(CLIENT)
                .because('the server, the replies, the matchers and the recorded requests need only the JDK and the JSON tree API of Micronaut, so that the stub works for a client of any kind')
                .check(classes)
    }

    void "the fixtures and the wire assertions do depend on the client, so that the rule above is not empty"() {
        expect:
        ['GraphQLFixtures', 'WireAssertions'].every { name ->
            classes.get("${ROOT}.${name}").directDependenciesFromSelf.any { CLIENT.test(it.targetClass) }
        }
    }

    void "the client is every class below its root package, a package that is added later included, and never the kit"() {
        given:
        def clientClasses = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages(CLIENT_ROOT)

        expect:
        CLIENT.test(clientClasses.get('io.micronaut.graphql.tools.client.OperationDescriptor'))
        CLIENT.test(clientClasses.get('io.micronaut.graphql.tools.client.exceptions.GraphQLClientException'))
        clientClasses.any { inPackageOrBelow(it.packageName, "${CLIENT_ROOT}.internal") && CLIENT.test(it) }
        !CLIENT.test(classes.get("${ROOT}.GraphQLFixtures"))
        !CLIENT.test(classes.get("${ROOT}.junit.GraphQLStubExtension"))
        clientClasses.findAll { !inPackageOrBelow(it.packageName, ROOT) }.every { CLIENT.test(it) }
    }

    void "no class depends on a server or a GraphQL engine"() {
        expect:
        noClasses().should().dependOnClassesThat(resideInAnyPackage('io.micronaut.http.server..', 'io.netty..', 'graphql..'))
                .because('the kit is built on the JDK, the JSON tree API of Micronaut and the descriptor of the client')
                .check(classes)
    }

    void "no class reflects"() {
        expect:
        noClasses().should().dependOnClassesThat(resideInAnyPackage('java.lang.reflect..', 'java.lang.invoke..')).check(classes)
    }
}

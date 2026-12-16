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
package io.micronaut.graphql.tools.security

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import spock.lang.Shared
import spock.lang.Specification

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/** The shared rules (reflection, Jackson, public API, extension point names) run over this module in `ArchitectureRulesSpec` of the library. This module also reaches the execution state through the context only. */
class SecurityArchitectureSpec extends Specification {

    static final String ROOT = 'io.micronaut.graphql.tools.security'

    @Shared JavaClasses classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT)

    void "no class depends on an internal package of the library: the module uses its public SPI"() {
        expect:
        noClasses().should().dependOnClassesThat(resideInAPackage('io.micronaut.graphql.tools.internal..')).check(classes)
    }

    void "no class reads a thread-local request: the principal comes from the context of the execution"() {
        expect:
        noClasses().should().dependOnClassesThat(resideInAPackage('io.micronaut.http.context..')).check(classes)
    }
}

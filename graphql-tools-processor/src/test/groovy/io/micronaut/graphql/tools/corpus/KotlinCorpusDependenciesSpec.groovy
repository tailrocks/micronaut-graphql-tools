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
package io.micronaut.graphql.tools.corpus

import spock.lang.Specification

/**
 * The external dependencies of the Kotlin corpus case builds come from one file that the seed of the dependency cache reads as well
 * (#1654): what a build gets from it is what the {@code corpus-kotlin} seed declares.
 */
class KotlinCorpusDependenciesSpec extends Specification {

    def 'a case build gets the lines of its build and its processor, with the platform version'() {
        when:
        List<String> lines = KotlinBatchCompiler.dependencyLines(build, processor, '5.2.10').readLines()

        then:
        lines.every { it.startsWith('    ') }
        lines.contains('    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core' + coroutines + '")')
        lines.contains('    ' + processor.configuration + '("' + inject + '")')
        lines.contains('    ' + processor.configuration + '(platform("io.micronaut.platform:micronaut-platform:5.2.10"))')
        lines.every { !it.contains('@micronaut@') && !it.contains('case:') && !it.contains('client:') }
        lines.any { it.contains('micronaut-serde-processor') } == (build == 'client')
        !lines.any { it.startsWith('    ' + other.configuration + '(') }

        where:
        build    | processor                            | other                                | coroutines | inject
        'case'   | KotlinBatchCompiler.Processor.KSP    | KotlinBatchCompiler.Processor.KAPT   | ':1.8.1'   | 'io.micronaut:micronaut-inject-kotlin'
        'case'   | KotlinBatchCompiler.Processor.KAPT   | KotlinBatchCompiler.Processor.KSP    | ':1.8.1'   | 'io.micronaut:micronaut-inject-java'
        'client' | KotlinBatchCompiler.Processor.KSP    | KotlinBatchCompiler.Processor.KAPT   | ''         | 'io.micronaut:micronaut-inject-kotlin'
        'client' | KotlinBatchCompiler.Processor.KAPT   | KotlinBatchCompiler.Processor.KSP    | ''         | 'io.micronaut:micronaut-inject-java'
    }

    def 'comments, blank lines and the lines of the other build are left out'() {
        expect:
        KotlinBatchCompiler.dependencyLines('# a comment\n\ncase: implementation("a:b:1")\nclient: implementation("c:d:2")\nksp("e:f")\nkapt("g:h")\nimplementation("i:j")\n',
                'case', KotlinBatchCompiler.Processor.KSP, '1') == '    implementation("a:b:1")\n    ksp("e:f")\n    implementation("i:j")'
    }

}

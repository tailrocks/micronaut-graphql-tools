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
package io.micronaut.graphql.tools.gradle.internal

import org.gradle.api.GradleException
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.NoSuchFileException
import java.nio.file.Path

class PathValidationSpec extends Specification {

    @TempDir
    Path dir

    def "a directory that a concurrent task removes while its path is resolved is looked up again"() {
        given:
        Path target = dir.resolve('build/generated/ksp/main/java')
        int calls = 0
        Path survivingAncestor = null

        when:
        Path resolved = PathValidation.physical(target) { Path ancestor ->
            if (++calls == 1) {
                throw new NoSuchFileException(ancestor.toString())
            }
            survivingAncestor = ancestor
            ancestor.toRealPath()
        }

        then:
        calls == 2
        survivingAncestor == dir
        resolved == survivingAncestor.toRealPath().resolve(survivingAncestor.relativize(target.toAbsolutePath().normalize()))
        resolved == dir.toRealPath().resolve('build/generated/ksp/main/java')
    }

    def "a path that keeps vanishing fails with the resolution error"() {
        given:
        Path target = dir.resolve('missing')
        int calls = 0

        when:
        PathValidation.physical(target) { Path ancestor -> calls++; throw new NoSuchFileException(ancestor.toString()) }

        then:
        def e = thrown(GradleException)
        e.message == "Cannot resolve directory path '${target.toAbsolutePath().normalize()}' for GraphQL path validation."
        e.cause instanceof NoSuchFileException
        calls == 5
    }
}

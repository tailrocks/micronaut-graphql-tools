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

import io.micronaut.graphql.tools.codegen.schema.CodegenVersionFile
import org.gradle.api.GradleException
import spock.lang.Specification

import java.nio.charset.StandardCharsets

/** The version stamps of the specs of a module become one stamp: one version, and the union of the packages. */
class CodegenStampsSpec extends Specification {

    private static final String COMMENT = '# The version of the generator that wrote the code of this module.\n'

    private static byte[] stamp(String body) {
        (COMMENT + body).getBytes(StandardCharsets.UTF_8)
    }

    private static String text(byte[] bytes) {
        new String(bytes, StandardCharsets.UTF_8)
    }

    def "one stamp, or equal stamps, are written as they are"() {
        given:
        def only = stamp('version=2.0.0\npackages=a.model,a.names\n')

        expect:
        CodegenStamps.merge([alpha: only]) == only
        CodegenStamps.merge([alpha: only, zeta: only.clone()]) == only
    }

    def "stamps of one version with different packages are merged into one sorted list"() {
        expect:
        text(CodegenStamps.merge([
                alpha: stamp('version=2.0.0\npackages=b.model,a.model\n'),
                zeta : stamp('version=2.0.0\npackages=c.model,a.model\n')])) ==
                COMMENT + 'version=2.0.0\npackages=a.model,b.model,c.model\n'
    }

    def "a stamp of an older generator has no packages and adds none"() {
        expect:
        text(CodegenStamps.merge([
                alpha: stamp('version=2.0.0\n'),
                zeta : stamp('version=2.0.0\npackages=z.model\n')])) == COMMENT + 'version=2.0.0\npackages=z.model\n'
        text(CodegenStamps.merge([alpha: stamp('version=2.0.0\n'), zeta: stamp('version=2.0.0\n')])) == COMMENT + 'version=2.0.0\n'
    }

    def "a merged stamp is the stamp that the generator writes for the union"() {
        given:
        def alpha = CodegenVersionFile.of('2.0.0', ['b.model', 'a.model']).content().getBytes(StandardCharsets.UTF_8)
        def zeta = CodegenVersionFile.of('2.0.0', ['c.model']).content().getBytes(StandardCharsets.UTF_8)

        expect:
        text(CodegenStamps.merge([alpha: alpha, zeta: zeta])) == CodegenVersionFile.of('2.0.0', ['a.model', 'b.model', 'c.model']).content()
    }

    def "a package with a non-ASCII letter survives the merge, as the generator writes the stamp in UTF-8"() {
        given:
        def alpha = CodegenVersionFile.of('2.0.0', ['caf\u00e9.mod\u00e8le']).content().getBytes(StandardCharsets.UTF_8)
        def zeta = CodegenVersionFile.of('2.0.0', ['a.model']).content().getBytes(StandardCharsets.UTF_8)

        expect:
        text(CodegenStamps.merge([alpha: alpha, zeta: zeta])) == CodegenVersionFile.of('2.0.0', ['a.model', 'caf\u00e9.mod\u00e8le']).content()
    }

    def "stamps of two versions fail with both spec names"() {
        when:
        CodegenStamps.merge([alpha: stamp('version=2.0.0\npackages=a\n'), zeta: stamp('version=2.0.1\npackages=z\n')])

        then:
        def failure = thrown(GradleException)
        failure.message == "The specs 'alpha' and 'zeta' generated different codegen version stamps."
    }
}

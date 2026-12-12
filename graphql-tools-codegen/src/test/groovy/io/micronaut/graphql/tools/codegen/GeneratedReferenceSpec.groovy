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

import io.micronaut.graphql.tools.codegen.schema.CodegenVersionFile
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * The reference check of generated sources: a refresh makes the check pass for each client style, a changed file fails with a
 * unified diff, and a missing or an extra file is listed.
 */
class GeneratedReferenceSpec extends Specification {

    @TempDir Path dir

    def "a refresh makes the check pass for DEFAULT and APOLLO_LEGACY"() {
        expect:
        def files = generate(style, style.name())
        def reference = dir.resolve("reference-${style.name()}")
        GeneratedReference.refresh(reference, files)
        def check = GeneratedReference.check(reference, files)
        check.passed()
        check.missing().empty
        check.extra().empty
        check.unifiedDiff() == null
        !files.empty

        where:
        style << [ClientStyle.DEFAULT, ClientStyle.APOLLO_LEGACY]
    }

    def "a changed reference file fails with a unified diff of the first file that differs"() {
        given:
        def files = generate(ClientStyle.APOLLO_LEGACY, 'changed')
        def reference = dir.resolve('reference-changed')
        GeneratedReference.refresh(reference, files)
        def target = files.find { it.path().endsWith('.java') }.path()
        def edited = Files.readString(reference.resolve(target)) + '// a reviewed edit\n'
        Files.writeString(reference.resolve(target), edited)

        when:
        def check = GeneratedReference.check(reference, files)

        then:
        !check.passed()
        check.firstDifference() == target
        check.unifiedDiff().startsWith("--- reference/${target}\n+++ generated/${target}\n@@ ")
        check.unifiedDiff().readLines().any { it.startsWith('-// a reviewed edit') }
        check.unifiedDiff().readLines().first().startsWith('--- reference/')
    }

    def "a reference file that is not generated is missing, and a generated file without a reference is extra"() {
        given:
        def files = generate(ClientStyle.DEFAULT, 'names')
        def reference = dir.resolve('reference-names')
        GeneratedReference.refresh(reference, files)
        def removed = files.find { it.path().endsWith('.java') }.path()
        Files.delete(reference.resolve(removed))
        Files.createDirectories(reference.resolve('stale'))
        Files.writeString(reference.resolve('stale/Old.java'), 'class Old {}\n')

        when:
        def check = GeneratedReference.check(reference, files)

        then:
        !check.passed()
        check.missing() == ['stale/Old.java']
        check.extra() == [removed]
    }

    def "a CRLF in the reference is read as LF and passes"() {
        given:
        def files = generate(ClientStyle.DEFAULT, 'crlf')
        def reference = dir.resolve('reference-crlf')
        GeneratedReference.refresh(reference, files)
        def target = files.first().path()
        Files.writeString(reference.resolve(target), Files.readString(reference.resolve(target)).replace('\n', '\r\n'),
                StandardCharsets.UTF_8)

        expect:
        GeneratedReference.check(reference, files).passed()
    }

    def "a refresh removes a reference file that is not generated, and the check passes afterwards"() {
        given:
        def files = generate(ClientStyle.DEFAULT, 'refresh')
        def reference = dir.resolve('reference-refresh')
        Files.createDirectories(reference.resolve('stale'))
        Files.writeString(reference.resolve('stale/Old.java'), 'class Old {}\n')

        when:
        GeneratedReference.refresh(reference, files)

        then:
        !Files.exists(reference.resolve('stale/Old.java'))
        GeneratedReference.check(reference, files).passed()
    }

    def "a version stamp in the reference directory is not compared"() {
        given:
        def files = generate(ClientStyle.DEFAULT, 'stamp')
        def reference = dir.resolve('reference-stamp')
        GeneratedReference.refresh(reference, files)
        Files.createDirectories(reference.resolve(CodegenVersionFile.PATH).parent)
        Files.writeString(reference.resolve(CodegenVersionFile.PATH), 'stamp\n')

        expect:
        GeneratedReference.check(reference, files).passed()
    }

    def "the diff of newline-terminated files counts no phantom line after the final newline"() {
        given:
        def reference = dir.resolve('reference-eof')
        Files.createDirectories(reference)
        Files.writeString(reference.resolve('a.txt'), 'a\n')

        when:
        def check = GeneratedReference.check(reference, [new GeneratedFile('a.txt', 'b\n')])

        then:
        check.unifiedDiff() == '--- reference/a.txt\n+++ generated/a.txt\n@@ -1,1 +1,1 @@\n-a\n+b\n'
    }

    def "a missing final newline is a difference and is marked in the diff"() {
        given:
        def reference = dir.resolve('reference-noeol')
        Files.createDirectories(reference)
        Files.writeString(reference.resolve('a.txt'), 'a')

        when:
        def check = GeneratedReference.check(reference, [new GeneratedFile('a.txt', 'a\n')])

        then:
        !check.passed()
        check.unifiedDiff() == '--- reference/a.txt\n+++ generated/a.txt\n@@ -1,1 +1,1 @@\n-a\n\\ No newline at end of file\n+a\n'
    }

    def "a symbolic link in the reference directory is rejected, and a refresh writes nothing through it"() {
        given:
        def outside = dir.resolve('outside.txt')
        Files.writeString(outside, 'keep\n')
        def reference = dir.resolve('reference-link')
        Files.createDirectories(reference)
        Files.createSymbolicLink(reference.resolve('a.txt'), outside)
        def files = [new GeneratedFile('a.txt', 'generated\n')]

        when:
        GeneratedReference.refresh(reference, files)

        then:
        def refreshed = thrown(IllegalArgumentException)
        refreshed.message.contains('symbolic link a.txt')
        Files.readString(outside) == 'keep\n'

        when:
        GeneratedReference.check(reference, files)

        then:
        thrown(IllegalArgumentException)
    }

    def "a symbolic link to a directory in the reference directory is rejected"() {
        given:
        def outside = Files.createDirectories(dir.resolve('outside-dir'))
        Files.writeString(outside.resolve('b.txt'), 'keep\n')
        def reference = dir.resolve('reference-dir-link')
        Files.createDirectories(reference)
        Files.createSymbolicLink(reference.resolve('sub'), outside)

        when:
        GeneratedReference.refresh(reference, [new GeneratedFile('sub/b.txt', 'generated\n')])

        then:
        thrown(IllegalArgumentException)
        Files.readString(outside.resolve('b.txt')) == 'keep\n'
    }

    def "a reference directory that is a symbolic link is rejected by a check and by a refresh, and nothing outside it is touched"() {
        given:
        def outside = Files.createDirectories(dir.resolve('outside-root'))
        Files.writeString(outside.resolve('victim.txt'), 'keep\n')
        def reference = dir.resolve('reviewed')
        Files.createSymbolicLink(reference, outside)
        def files = [new GeneratedFile('pkg/A.java', 'generated\n')]

        when:
        GeneratedReference.refresh(reference, files)

        then:
        def refreshed = thrown(IllegalArgumentException)
        refreshed.message.contains('is a symbolic link')
        Files.readString(outside.resolve('victim.txt')) == 'keep\n'
        !Files.exists(outside.resolve('pkg'))

        when:
        GeneratedReference.check(reference, files)

        then:
        thrown(IllegalArgumentException)

        when:
        GeneratedReference.digest(reference)

        then:
        thrown(IllegalArgumentException)
    }

    def "a reference directory that is a dangling symbolic link is rejected, and the link target is not created"() {
        given:
        def target = dir.resolve('not-there')
        def reference = dir.resolve('reviewed-dangling')
        Files.createSymbolicLink(reference, target)

        when:
        GeneratedReference.refresh(reference, [new GeneratedFile('A.java', 'x\n')])

        then:
        thrown(IllegalArgumentException)
        !Files.exists(target)
    }

    def "a reference directory under a parent that is a symbolic link is used through that parent"() {
        given:
        def real = Files.createDirectories(dir.resolve('real-parent'))
        def parent = dir.resolve('parent-link')
        Files.createSymbolicLink(parent, real)
        def reference = parent.resolve('reviewed')

        when:
        GeneratedReference.refresh(reference, [new GeneratedFile('A.java', 'x\n')])

        then:
        Files.readString(real.resolve('reviewed/A.java')) == 'x\n'
        GeneratedReference.check(reference, [new GeneratedFile('A.java', 'x\n')]).passed()
    }

    def "a generated path that leaves the reference directory is rejected"() {
        when:
        GeneratedReference.refresh(dir.resolve('reference-escape'), [new GeneratedFile('../escaped.txt', 'x\n')])

        then:
        thrown(IllegalArgumentException)
        !Files.exists(dir.resolve('escaped.txt'))
    }

    private List<GeneratedFile> generate(ClientStyle style, String name) {
        def schema = dir.resolve("${name}.graphqls")
        Files.writeString(schema, 'type Query { book(id: ID!): Book }\ntype Book { id: ID! title: String }\n')
        def operation = dir.resolve("${name}.graphql")
        Files.writeString(operation, 'query GetBook($id: ID!) { book(id: $id) { id title } }\n')
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(style).build()
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOperationFiles(operation)
                .withOutputDirectory(dir.resolve("out-${name}")).withOptions(options).build().generate()
        assert result.diagnostics().empty
        return result.files()
    }
}

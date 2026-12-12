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
package io.micronaut.graphql.tools.maven

import org.apache.maven.plugin.MojoFailureException
import org.apache.maven.plugin.testing.MojoRule
import org.junit.Rule
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * The reference directory of the goal: a refresh writes it, a check of the same sources passes, and a changed file fails the goal with
 * the unified diff of that file. The fingerprint of the goal changes with the reference, so a changed file is never skipped as up to date.
 */
class GenerateMojoReferenceSpec extends Specification {

    private static final String CONFIG = '<packageName>example.api</packageName>'
    private static final String REFERENCE = '<referenceDirectory>reviewed</referenceDirectory>'
    private static final Map<String, String> SCHEMA = ['src/main/resources/graphql/schema.graphqls': 'type Query { pet: Pet } type Pet { name: String }']

    @Rule
    MojoRule rule = new MojoRule()

    @TempDir
    Path dir

    def "a refresh writes the reference directory, and a check of the same sources passes"() {
        when:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>', SCHEMA).mojo.execute()

        then:
        Files.readString(dir.resolve('reviewed/example/api/model/Pet.java')).contains('record Pet')

        when:
        MojoProject.create(rule, dir, CONFIG + REFERENCE, SCHEMA).mojo.execute()

        then:
        noExceptionThrown()
    }

    def "a changed reference file fails the goal with the unified diff of that file"() {
        given:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>', SCHEMA).mojo.execute()
        def pet = dir.resolve('reviewed/example/api/model/Pet.java')
        Files.writeString(pet, Files.readString(pet) + '// a reviewed edit\n')

        when:
        MojoProject.create(rule, dir, CONFIG + REFERENCE, SCHEMA).mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('differ from the reference directory')
        e.message.contains('-// a reviewed edit')
    }

    def "a refresh without a reference directory fails the goal"() {
        when:
        MojoProject.create(rule, dir, CONFIG + '<refresh>true</refresh>', SCHEMA).mojo.execute()

        then:
        thrown(MojoFailureException)
        !Files.exists(dir.resolve('target/generated-sources/graphql-tools/.graphql-tools-generated'))
    }

    def "a check fails the goal when no schema file matches any more, because every reference file is missing"() {
        given:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>', SCHEMA).mojo.execute()
        Files.delete(dir.resolve('src/main/resources/graphql/schema.graphqls'))

        when:
        MojoProject.create(rule, dir, CONFIG + REFERENCE).mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('Missing generated file example/api/model/Pet.java')
    }

    def "a refresh removes the reference files when no schema file matches any more"() {
        given:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>', SCHEMA).mojo.execute()
        assert Files.exists(dir.resolve('reviewed/example/api/model/Pet.java'))
        Files.delete(dir.resolve('src/main/resources/graphql/schema.graphqls'))

        when:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>').mojo.execute()

        then:
        !Files.exists(dir.resolve('reviewed/example/api/model/Pet.java'))
    }

    def "a symbolic link in the reference directory fails the goal"() {
        given:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>', SCHEMA).mojo.execute()
        def outside = dir.resolve('outside.txt')
        Files.writeString(outside, 'keep\n')
        Files.createSymbolicLink(dir.resolve('reviewed/link.txt'), outside)

        when:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>').mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('symbolic link')
        Files.readString(outside) == 'keep\n'
    }

    def "a reference directory that is a symbolic link fails the goal, and nothing outside it is written"() {
        given:
        def outside = Files.createDirectories(dir.resolve('outside'))
        Files.writeString(outside.resolve('victim.txt'), 'keep\n')
        Files.createSymbolicLink(dir.resolve('reviewed'), outside)

        when:
        MojoProject.create(rule, dir, CONFIG + REFERENCE + '<refresh>true</refresh>', SCHEMA).mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('is a symbolic link')
        Files.readString(outside.resolve('victim.txt')) == 'keep\n'
        Files.list(outside).withCloseable { it.count() } == 1
    }

    def "a reference directory below a symbolic link parent inside the project fails the goal, and nothing outside it is written"() {
        given:
        def outside = Files.createDirectories(dir.resolve('outside-parent'))
        Files.writeString(outside.resolve('victim.txt'), 'keep\n')
        Files.createSymbolicLink(dir.resolve('refs'), outside)
        def reference = '<referenceDirectory>refs/reviewed</referenceDirectory>'

        when:
        MojoProject.create(rule, dir, CONFIG + reference + '<refresh>true</refresh>', SCHEMA).mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('below the symbolic link')
        Files.list(outside).withCloseable { it.map { it.fileName.toString() }.toList() } == ['victim.txt']

        when:
        MojoProject.create(rule, dir, CONFIG + reference, SCHEMA).mojo.execute()

        then:
        thrown(MojoFailureException)
        Files.list(outside).withCloseable { it.count() } == 1
    }

    def "a reference directory outside the project fails the goal"() {
        when:
        MojoProject.create(rule, dir, CONFIG + '<referenceDirectory>../elsewhere</referenceDirectory><refresh>true</refresh>', SCHEMA).mojo.execute()

        then:
        def e = thrown(MojoFailureException)
        e.message.contains('is not inside the project directory')
        !Files.exists(dir.resolveSibling('elsewhere'))
    }
}

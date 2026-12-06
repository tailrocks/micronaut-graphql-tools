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

import spock.lang.Shared
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.regex.Pattern

/**
 * The code generation pages of the guide: the option reference lists every option with the default of the README, and the code of
 * the pages that show a build comes from samples that the build of this repository compiles, never from pasted text.
 */
class CodegenGuideSpec extends Specification {

    static final String GUIDE = 'src/main/docs/guide'
    static final List<String> CODE_PAGES = ['codegen/distribution.adoc', 'codegen/gradlePlugin.adoc', 'codegen/mavenPlugin.adoc']
    static final Pattern INCLUDE = Pattern.compile('^include::\\{(samples|golden|callers)}/(\\S+?)\\[(?:tags=(.*))?]\\s*$')

    @Shared Path root = Paths.get(System.getProperty('codegen.repository'))

    def "the option reference lists every option, with the default of the README"() {
        given:
        def guide = rows(root.resolve("${GUIDE}/codegen/generatorOptions.adoc"), '|===', '| ')
        def readme = Files.readString(Paths.get(System.getProperty('codegen.readme')))
        def readmeRows = readme.substring(readme.indexOf('| Option |')).readLines().takeWhile { it.startsWith('|') }.drop(2)
                .collect { line -> line.substring(1, line.length() - 1).split(' \\| ').collect { it.trim() } }

        expect:
        Options.getRecordComponents()*.name.every { name -> guide.any { it[0].contains("`${name}`") } }
        readmeRows.every { row -> guide.any { it[0] == row[0] && it[2] == row[2] } }
        guide.every { !it[2].isEmpty() }
    }

    def "the pages that show a build include their code from samples"() {
        given:
        def pasted = []
        // SDL and shell examples are not code of a build or of the application
        (CODE_PAGES.collect { [it, 'java|kotlin|groovy|xml'] } + [['codegen.adoc', 'java|kotlin|groovy|xml']]).each { page, languages ->
            def lines = Files.readAllLines(root.resolve("${GUIDE}/${page}"))
            lines.eachWithIndex { line, i ->
                if (line =~ /^\[source,(${languages})[,\]]/) {
                    def body = lines.drop(i + 2).takeWhile { it != '----' }
                    if (lines[i + 1] != '----' || body.size() != 1 || !INCLUDE.matcher(body[0]).matches()) {
                        pasted << "${page}:${i + 1}"
                    }
                }
            }
        }

        expect:
        assert pasted.empty : "These code blocks are pasted, include a tagged region of a sample instead:\n  " + pasted.join('\n  ')
    }

    def "every include of the code generation pages names an existing file and its tags"() {
        given:
        def problems = []
        int checked = 0
        (CODE_PAGES + ['codegen.adoc']).each { page ->
            Files.readAllLines(root.resolve("${GUIDE}/${page}")).eachWithIndex { line, i ->
                def m = INCLUDE.matcher(line)
                if (!m.matches()) {
                    return
                }
                checked++
                def base = [samples: 'test-suite-build/samples', golden: 'graphql-tools-codegen/src/test/resources/golden',
                            callers: 'graphql-tools-codegen/src/test/resources'][m.group(1)]
                def file = root.resolve(base).resolve(m.group(2))
                if (!Files.isRegularFile(file)) {
                    problems << "${page}:${i + 1}: no file ${root.relativize(file)}"
                    return
                }
                def content = Files.readString(file)
                (m.group(3) ?: '').split('[;,]').collect { it.trim() }.findAll { it }.collect { it.startsWith('!') ? it.substring(1) : it }.each { tag ->
                    if (!content.contains("tag::${tag}[]") || !content.contains("end::${tag}[]")) {
                        problems << "${page}:${i + 1}: ${root.relativize(file)} has no tag ${tag}"
                    }
                }
            }
        }

        expect:
        checked > 10
        assert problems.empty : "Include gaps:\n  " + problems.join('\n  ')
    }

    def "the sample application is built the ways that the distribution page documents"() {
        given:
        def page = Files.readString(root.resolve("${GUIDE}/codegen/distribution.adoc"))
        def test = Files.readString(root.resolve('test-suite-build/src/test/java/io/micronaut/graphql/tools/buildtools/CodegenApplicationSampleTest.java'))

        expect:
        ['modes/maven-local.settings.gradle.kts', 'modes/included-build.settings.gradle.kts', 'settings.gradle.kts', 'modes/groovy-dsl/build.gradle.groovy']
                .every { page.contains("codegen-application/${it}") }
        test.contains('theApplicationBuildsFromMavenLocal') && test.contains('theApplicationBuildsFromAnIncludedBuild') && test.contains('theApplicationBuildsFromARepository')
    }

    private static List<List<String>> rows(Path page, String fence, String prefix) {
        def lines = Files.readAllLines(page)
        def start = lines.indexOf(fence)
        lines.drop(start + 1).takeWhile { it != fence }.findAll { it.startsWith(prefix) }.drop(1)
                .collect { it.substring(2).split(' \\| ', 3).collect { it.trim() } }
    }
}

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
package io.micronaut.graphql.tools.docs

import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.core.importer.ClassFileImporter
import groovy.json.JsonSlurper
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import spock.lang.Shared
import spock.lang.Specification

import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.regex.Pattern

class DocsCoverageSpec extends Specification {

    static final String KEY_PREFIX = 'micronaut.graphql.tools.'
    static final String GUIDE = 'src/main/docs/guide'
    static final Pattern ENTRY = Pattern.compile('^(exception|annotation|config-key):(\\S+)\\s+#\\s+(.+\\(#\\d+\\))$')
    static final Pattern SNIPPET = Pattern.compile('^snippet::(\\S+?)\\[(.*)]\\s*$')
    // A snippet class has the same name in the Java, Kotlin and Groovy suites, and no Spec-to-Test mapping: the Groovy
    // specs are *Spec, and a snippet of a Groovy class names the class as the suite declares it (#800).
    static final Map<String, List<String>> SUITES = [
            java  : ['test-suite-java', 'java', 'java'],
            kotlin: ['test-suite-kotlin', 'kotlin', 'kt'],
            groovy: ['test-suite-groovy', 'groovy', 'groovy']
    ]

    @Shared Path root = findRoot()
    @Shared String docText = docFiles().collect { Files.readString(it) }.join('\n')
    @Shared Map<String, Map<String, String>> allowlist = readAllowlist()

    def "every configuration key is documented"() {
        given:
        def keys = configurationKeys()

        expect:
        keys.size() >= 12
        failures('config-key', keys, 'README.md or the guide page src/main/docs/guide/configuration.adoc').empty
    }

    def "every public exception is documented"() {
        given:
        def names = publicClasses('exceptions', Throwable)

        expect:
        names == [SchemaBindingException.simpleName]
        failures('exception', names, 'the error reference: src/main/docs/guide/exceptions.adoc (or README.md)').empty
    }

    def "every public exception of the client is documented with its code"() {
        given:
        def names = publishedClasses('io.micronaut.graphql.tools.client.exceptions', 'java.lang.Throwable')

        expect:
        names == ['GraphQLClientException', 'GraphQLConnectionRejectedException', 'GraphQLConnectionTimeoutException', 'GraphQLErrorsException',
                  'GraphQLSubprotocolException', 'GraphQLSubscriptionException', 'GraphQLSubscriptionOverflowException', 'GraphQLTransportException']
        failures('exception', names, 'the client errors section of src/main/docs/guide/exceptions.adoc').empty
        def clientErrors = Files.readString(root.resolve(GUIDE + '/exceptions.adoc'))
        clientErrors.contains('[[clientErrors]]')
        clientErrors.contains('* `subscription-overflow` (api:io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionOverflowException[]):')
    }

    def "the client types are listed on the public API page"() {
        given:
        def page = Files.readString(root.resolve(GUIDE + '/publicApi.adoc'))
        def types = publishedClasses('io.micronaut.graphql.tools.client', 'java.lang.Object') + publishedClasses('io.micronaut.graphql.tools.client.exceptions', 'java.lang.Object') +
                publishedClasses('io.micronaut.graphql.tools.client.observer', 'java.lang.Object')

        expect:
        types.size() >= 9
        types.findAll { !page.contains('`' + it + '`') }.empty
    }

    def "the client surface section of the public API page names members that exist and the experimental client types"() {
        given:
        def page = Files.readString(root.resolve(GUIDE + '/publicApi.adoc'))
        def section = page.substring(page.indexOf('[[clientSurface]]'))
        def listed = Pattern.compile('`(\\w+)#(\\w+)`').matcher(section).collect { [it[1], it[2]] }.unique()
        def classes = new ClassFileImporter().importPath(clientClassesDirectory())
        def published = classes.findAll { it.packageName.startsWith('io.micronaut.graphql.tools.client') && !it.packageName.contains('.internal') }

        expect:
        listed.size() >= 20
        listed.collect { it[0] }.unique().toSorted() == ['GraphQLHttpClient', 'GraphQLSession', 'GraphQLTransportException', 'GraphQLWebSocketClient',
                                                         'InputValue', 'OperationDescriptor']
        listed.findAll { type, member ->
            def match = published.find { it.simpleName == type && it.enclosingClass.empty }
            match == null || !match.methods.any { it.name == member && it.modifiers.contains(JavaModifier.PUBLIC) }
        }.empty
        // @Experimental has source retention, so the marks are read from the sources
        experimentalTypes().findAll { name -> published.any { it.simpleName == name } } == ['GraphQLClientObserver', 'GraphQLClientOutcome']
        section.contains('except `GraphQLClientObserver` and `GraphQLClientOutcome`, the two types of the client module that carry `@Experimental`')
    }

    private static Path clientClassesDirectory() {
        def dirs = System.getProperty('published.modules.classes').split(File.pathSeparator)
                .collect { Paths.get(it) }
                .findAll { Files.isDirectory(it.resolve('io/micronaut/graphql/tools/client/exceptions')) }
        assert dirs.size() == 1: "Expected the client package in one published module, found ${dirs}"
        dirs[0]
    }

    def "the error reference names the base class and the accessor of the code"() {
        given:
        def page = Files.readString(root.resolve(GUIDE + '/exceptions.adoc'))

        expect:
        SchemaBindingException.superclass == io.micronaut.context.exceptions.ConfigurationException
        SchemaBindingException.declaredMethods*.name.contains('getCode')
        !SchemaBindingException.declaredMethods*.name.contains('code')
        page.contains('ConfigurationException')
        page.contains('SchemaBindingException#getCode()')
        Files.readString(root.resolve(GUIDE + '/migration/fromSnapshot.adoc')).contains('BC-41')
        Files.readString(root.resolve(GUIDE + '/breaks.adoc')).contains('BC-41')
    }

    def "the configuration reference lists every check code"() {
        given:
        def page = Files.readString(root.resolve(GUIDE + '/configuration/checkSeverity.adoc'))

        expect:
        BindingCode.values().findAll { it.isCheck() }.every { page.contains('`' + it.getCode() + '`') }
    }

    def "every public annotation is documented"() {
        given:
        def names = publicAnnotations()

        expect:
        names.contains(GraphQLField.simpleName)
        names.containsAll(['GraphQLClient', 'GraphQLOperation', 'GraphQLVariable'])
        failures('annotation', names, 'a guide page under src/main/docs/guide (or README.md)').empty
    }

    def "every snippet exists with its tags in the Java, Kotlin and Groovy suites"() {
        given:
        def problems = []
        int checked = 0
        guidePages().each { page ->
            Files.readAllLines(page).eachWithIndex { line, i ->
                def m = SNIPPET.matcher(line)
                if (!m.matches()) {
                    return
                }
                def attrs = parseAttributes(m.group(2))
                if (attrs.containsKey('project')) {
                    return
                }
                checked++
                def where = "${root.relativize(page)}:${i + 1}"
                def source = attrs.source ?: 'test'
                if (source == '{guide-input-source}') {
                    source = System.getProperty('guide-input-source', '../build-guide-inputs/ksp')
                }
                def tags = (attrs.tags ?: '').split(',').collect { it.trim() }.findAll { it }
                SUITES.each { language, suite ->
                    def base = attrs['project-base'] ?: 'test-suite'
                    def file = root.resolve("${base}-${language}/src/${source}/${suite[1]}/${m.group(1).replace('.', '/')}.${suite[2]}")
                    if (!Files.isRegularFile(file)) {
                        problems << "${where}: no ${language} file ${root.relativize(file)} for snippet ${m.group(1)}"
                        return
                    }
                    def content = Files.readString(file)
                    tags.each { tag ->
                        if (!content.contains("tag::${tag}[]") || !content.contains("end::${tag}[]")) {
                            problems << "${where}: ${root.relativize(file)} has no tag ${tag} (tag::${tag}[] and end::${tag}[])"
                        }
                    }
                }
            }
        }

        expect:
        checked > 0
        assert problems.empty : "Snippet gaps (fix the page or add the file or tag in all three suites):\n  " + problems.join('\n  ')
    }

    def "the allowlist has only live entries"() {
        given:
        def stale = []
        def configurationKeys = configurationKeys()
        def exceptions = publicClasses('exceptions', Throwable)
        def annotations = publicAnnotations()
        allowlist.each { key, entry ->
            def kind = entry.kind
            def name = entry.name
            def universe = [exception: exceptions, annotation: annotations, 'config-key': configurationKeys][kind]
            if (!universe.contains(name)) {
                stale << "${key}: no such public ${kind} any more; delete the entry"
            } else if (isDocumented(kind, name)) {
                stale << "${key}: is documented now; delete the entry"
            }
        }

        expect:
        assert stale.empty : "Stale entries in docs-coverage-allowlist.txt:\n  " + stale.join('\n  ')
    }

    def "every experimental type is called experimental on every page that names it"() {
        given:
        def types = experimentalTypes()
        def problems = []
        docFiles().each { page ->
            def text = Files.readString(page)
            types.each { type ->
                if (Pattern.compile("(?<!\\w)${Pattern.quote(type)}(?!\\w)").matcher(text).find() &&
                        !text.toLowerCase().contains('experimental')) {
                    problems << "${root.relativize(page)} names ${type} but never says that it is experimental"
                }
            }
        }

        expect:
        types.contains('DataLoaderBatchStatistics')
        assert problems.empty : "Say 'experimental' on each page (link to <<experimentalTypes>>):\n  " + problems.join('\n  ')
    }

    def "the customization page lists exactly the experimental types"() {
        given:
        def page = Files.readString(root.resolve(GUIDE + '/customization.adoc'))
        def sentence = Pattern.compile('carr(?:y|ies) it: ([^.]*)\\.').matcher(page)

        expect:
        sentence.find()
        Pattern.compile('`(\\w+)`').matcher(sentence.group(1)).collect { it[1] }.toSorted() == experimentalTypes()
    }

    private List<String> experimentalTypes() {
        def sources = Files.list(root).withCloseable { stream ->
            stream.filter { it.fileName.toString().startsWith('graphql-tools') }
                    .map { it.resolve('src/main/java') }
                    .filter { Files.isDirectory(it) }
                    .toList()
        }
        def types = sources.collectMany { dir ->
            Files.walk(dir).withCloseable { stream ->
                stream.filter { it.toString().endsWith('.java') && Files.readString(it).contains('\n@Experimental\n') }
                        .map { it.fileName.toString() - '.java' }
                        .toList()
            }
        }.toSorted()
        assert !types.empty : 'No @Experimental type found in the library modules'
        types
    }

    private List<String> failures(String kind, Collection<String> names, String page) {
        def missing = names.findAll { !allowlist.containsKey("${kind}:${it}".toString()) && !isDocumented(kind, it) }
        assert missing.empty: "The ${kind} ${missing.size() == 1 ? 'is' : 'items are'} not documented: ${missing.sort().join(', ')}. " +
                "Mention ${missing.size() == 1 ? 'it' : 'each'} in ${page}. " +
                "Only a deliberate decision with a tracker issue allows a gap: add it to docs-coverage-allowlist.txt."
        missing
    }

    private boolean isDocumented(String kind, String name) {
        def quoted = Pattern.quote(name)
        def pattern = kind == 'config-key' ?
                Pattern.compile("(?<![\\w.-])${quoted}(?![\\w-]|\\.[\\w-])") :
                Pattern.compile("(?<!\\w)${quoted}(?!\\w)")
        pattern.matcher(docText).find()
    }

    private static List<String> configurationKeys() {
        def files = System.getProperty('published.modules.classes').split(File.pathSeparator).collect {
            Paths.get(it).resolve('META-INF/spring-configuration-metadata.json')
        }.findAll { Files.isRegularFile(it) }
        def keys = files.collectMany { file ->
            def parsed = new JsonSlurper().parse(file.toFile()) as Map
            // get(), not parsed.properties: Groovy 5 reads that as the Map's bean properties, not the JSON member
            ((List<Map>) parsed.get('properties')).collect { it.get('name') as String }
        }.findAll { it.startsWith(KEY_PREFIX) }
        assert !keys.empty: 'No generated configuration metadata found for ' + KEY_PREFIX
        keys.unique().sort()
    }

    private static List<String> publicClasses(String subPackage, Class<?> type) {
        def location = Paths.get(GraphQLField.protectionDomain.codeSource.location.toURI())
        assert Files.isDirectory(location): "Expected the main classes in a directory, not ${location}"
        def packageName = "io.micronaut.graphql.tools.${subPackage}"
        def dir = location.resolve(packageName.replace('.', '/'))
        Files.list(dir).withCloseable { stream ->
            stream.map { it.fileName.toString() }
                    .filter { it.endsWith('.class') && !it.contains('$') && it != 'package-info.class' }
                    .map { it.substring(0, it.length() - '.class'.length()) }
                    .map { Class.forName("${packageName}.${it}") }
                    .filter { Modifier.isPublic(it.modifiers) && type.isAssignableFrom(it) }
                    .map { it.simpleName }
                    .toList()
        }.toSorted()
    }

    private static List<String> publishedClasses(String packageName, String superType) {
        // the module that holds a package is the one with class files in its directory: a module can hold a package below it (the client
        // testing module holds io.micronaut.graphql.tools.client.testing), so a directory of the package alone does not tell
        def dirs = System.getProperty('published.modules.classes').split(File.pathSeparator)
                .collect { Paths.get(it) }
                .findAll { holdsClassesOf(it.resolve(packageName.replace('.', '/'))) }
        assert dirs.size() == 1: "Expected the package ${packageName} in one published module, found ${dirs}"
        new ClassFileImporter().importPath(dirs[0].resolve(packageName.replace('.', '/')))
                .findAll { it.packageName == packageName && it.enclosingClass.empty && it.name != packageName + '.package-info' &&
                        it.modifiers.contains(JavaModifier.PUBLIC) && it.isAssignableTo(superType) }
                .collect { it.simpleName }.toSorted()
    }

    private static boolean holdsClassesOf(Path packageDirectory) {
        Files.isDirectory(packageDirectory) && Files.list(packageDirectory).withCloseable { files -> files.anyMatch { it.toString().endsWith('.class') } }
    }

    private static List<String> publicAnnotations() {
        def names = publicClasses('annotation', java.lang.annotation.Annotation)
        def packageName = 'io.micronaut.graphql.tools.client.annotation'
        def roots = System.getProperty('published.modules.classes').split(File.pathSeparator).collect { Paths.get(it) }
        def clientNames = roots.findAll { Files.isDirectory(it.resolve(packageName.replace('.', '/'))) }.collectMany { root ->
            def loader = new URLClassLoader([root.toUri().toURL()] as URL[], DocsCoverageSpec.classLoader)
            Files.list(root.resolve(packageName.replace('.', '/'))).withCloseable { stream ->
                stream.map { it.fileName.toString() }
                        .filter { it.endsWith('.class') && !it.contains('$') && it != 'package-info.class' }
                        .map { Class.forName("${packageName}.${it - '.class'}", false, loader) }
                        .filter { Modifier.isPublic(it.modifiers) && java.lang.annotation.Annotation.isAssignableFrom(it) }
                        .map { it.simpleName }
                        .toList()
            }
        }
        (names + clientNames).toSorted()
    }

    private List<Path> guidePages() {
        Files.walk(root.resolve(GUIDE)).withCloseable { stream ->
            stream.filter { it.toString().endsWith('.adoc') && Files.isRegularFile(it) }.sorted().toList()
        }
    }

    private List<Path> docFiles() {
        guidePages() + [root.resolve('README.md')]
    }

    private static Map<String, String> parseAttributes(String text) {
        def result = [:]
        def m = Pattern.compile('([\\w-]+)="([^"]*)"').matcher(text)
        while (m.find()) {
            result[m.group(1)] = m.group(2)
        }
        result
    }

    private Map<String, Map<String, String>> readAllowlist() {
        def lines = getClass().getResourceAsStream('/docs-coverage-allowlist.txt').getText('UTF-8').readLines()
        def result = [:]
        lines.findAll { it.trim() && !it.startsWith('#') }.each { line ->
            def m = ENTRY.matcher(line)
            assert m.matches(): "Bad allowlist line (want 'kind:name # reason (#issue)'): ${line}"
            result["${m.group(1)}:${m.group(2)}".toString()] = [kind: m.group(1), name: m.group(2)]
        }
        result
    }

    private static Path findRoot() {
        def dir = System.getProperty('docs.root')
        assert dir: 'The docs.root system property is not set; the build sets it for the test task'
        Paths.get(dir)
    }
}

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

import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import javax.tools.ToolProvider

class DirectiveAnnotationsSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = DirectiveAnnotationsSpec.getResourceAsStream('/schema/directive-annotations.graphqls').text
    static final String DEPRECATED_SCHEMA = DirectiveAnnotationsSpec.getResourceAsStream('/schema/deprecated-directive-annotations.graphqls').text

    static final String SECURED = 'com.example.Secured("{{role}}")'
    static final String DEPRECATED_ANNOTATION = 'com.example.Legacy("{{reason}}")'
    static final String JAVA_DEPRECATED_ANNOTATION = 'java.lang.Deprecated(since = "schema")'
    static final String KOTLIN_DEPRECATED_ANNOTATION = 'kotlin.Deprecated("Mapped: {{reason}}")'

    static final String RESOLVER_METHOD_SCHEMA = 'type Query { old: String @deprecated }\n'
    static final String ENUM_VALUE_SCHEMA = 'enum State { OLD @deprecated }\ntype Query { state: State }\n'
    static final String ARGUMENT_SCHEMA = 'type Query { lookup(value: String @deprecated(reason: "Use another value")): String }\n'
    static final String OUTPUT_MODEL_SCHEMA = 'type Item { oldName: String @deprecated(reason: "Use another value") } type Query { item: Item }\n'
    static final String INPUT_MODEL_SCHEMA = 'input Filter { oldName: String @deprecated(reason: "Use another value") } type Query { search(filter: Filter): String }\n'

    /**
     * The Kotlin compiles of the spec, in one kotlinc call: each case has a package of its own, and the annotation stub that the
     * mapped annotation names is a case of its own, because it is written in the package {@code com.example}.
     */
    static final KotlinBatch KOTLIN = new KotlinBatch()
            .add('legacy-stub') { [deprecatedAnnotationStub(Language.KOTLIN)] }
            .add('deprecated-schema') { batchFiles('k1', DEPRECATED_SCHEMA, DEPRECATED_ANNOTATION) }
            .add('platform-resolver-method') { batchFiles('k2', RESOLVER_METHOD_SCHEMA, KOTLIN_DEPRECATED_ANNOTATION) }
            .add('platform-enum-value') { batchFiles('k3', ENUM_VALUE_SCHEMA, KOTLIN_DEPRECATED_ANNOTATION) }
            .add('resolver-argument') { batchFiles('k4', ARGUMENT_SCHEMA, KOTLIN_DEPRECATED_ANNOTATION) }
            .add('output-model') { batchFiles('k5', OUTPUT_MODEL_SCHEMA, KOTLIN_DEPRECATED_ANNOTATION) }
            .add('input-model') { batchFiles('k6', INPUT_MODEL_SCHEMA, KOTLIN_DEPRECATED_ANNOTATION) }

    private static List<GeneratedFile> batchFiles(String packageSuffix, String schema, String annotation) {
        KotlinBatch.generate(schema, Options.builder().packageName('com.example.' + packageSuffix).language(Language.KOTLIN)
                .directiveAnnotations([deprecated: annotation]).build())
    }

    @Unroll
    def "#name matches the golden snapshot and compiles with the annotations on the classpath"() {
        given:
        def files = generate(options)

        expect:
        new GoldenFiles().assertMatches('annotation-options-' + name, files.findAll { it.path().contains('/model/') || it.path().contains('/resolver/') })
        new JavaInMemoryCompiler().assertCompiles(files + stubs())

        where:
        name       | options
        'directive' | base().directiveAnnotations([auth: SECURED, audited: 'com.example.Audited']).build()
        'contract' | base().contractAnnotations(['com.example.Audited', '@com.example.Limit(max = 10, names = {"a", "b"})']).build()
        'model'    | base().modelAnnotations(['com.example.Audited']).build()
    }

    @Unroll
    def "the deprecated mapping reaches every emitted element in #name output and compiles"() {
        given:
        def options = base().language(language).directiveAnnotations([deprecated: DEPRECATED_ANNOTATION]).build()
        def result = run(DEPRECATED_SCHEMA, options)
        def annotated = result.files().findAll { it.path().contains('/model/') || it.path().contains('/resolver/') }

        expect:
        !result.diagnostics().any { it.severity() == Diagnostic.Severity.ERROR }
        !result.diagnostics().any { it.code() == Diagnostic.UNUSED_DIRECTIVE_ANNOTATION }
        new GoldenFiles().assertMatches('deprecated-directive-annotations-' + name, annotated)
        assertCompiles(result.files(), language)

        where:
        name     | language
        'java'   | Language.JAVA
        'kotlin' | Language.KOTLIN
        'groovy' | Language.GROOVY
    }

    @Unroll
    def "a deprecated mapping is used when only a #target is deprecated"() {
        when:
        def result = run(schema, base().directiveAnnotations([deprecated: DEPRECATED_ANNOTATION]).build())

        then:
        !result.diagnostics().any { it.code() == Diagnostic.UNUSED_DIRECTIVE_ANNOTATION }
        result.files().any { it.content().contains('Legacy("No longer supported")') }

        where:
        target           | schema
        'enum value'     | 'enum State { OLD @deprecated }\ntype Query { state: State }\n'
        'field argument' | 'type Query { lookup(value: String @deprecated): String }\n'
    }

    @Unroll
    def "the deprecated mapping can use the #name platform annotation on a #target"() {
        given:
        def schema = target == 'resolver method' ? RESOLVER_METHOD_SCHEMA : ENUM_VALUE_SCHEMA
        def result = run(schema, base().language(language).directiveAnnotations([deprecated: annotation]).build())

        when:
        if (language == Language.JAVA) {
            new JavaInMemoryCompiler().assertCompiles(result.files())
        } else {
            KOTLIN.assertCompiles(target == 'resolver method' ? 'platform-resolver-method' : 'platform-enum-value')
        }

        then:
        !result.diagnostics().any { it.severity() == Diagnostic.Severity.ERROR }
        def sourceName = target == 'resolver method' ? 'OldQueryResolver' : 'State'
        def source = result.files().find { it.path().endsWith(sourceName + (language == Language.JAVA ? '.java' : '.kt')) }.content()
        def annotationPattern = language == Language.JAVA
                ? ~/@Deprecated\s*\(\s*since\s*=\s*"schema"\s*\)/
                : ~/@Deprecated\s*\(\s*"Mapped: No longer supported"\s*\)/
        source.find(annotationPattern) != null
        source.contains('@deprecated No longer supported')

        where:
        name     | target           | language      | annotation
        'Java'   | 'resolver method' | Language.JAVA | JAVA_DEPRECATED_ANNOTATION
        'Java'   | 'enum value'      | Language.JAVA | JAVA_DEPRECATED_ANNOTATION
        'Kotlin' | 'resolver method' | Language.KOTLIN | KOTLIN_DEPRECATED_ANNOTATION
        'Kotlin' | 'enum value'      | Language.KOTLIN | KOTLIN_DEPRECATED_ANNOTATION
    }

    @Unroll
    def "the deprecated platform mapping compiles on the #site"() {
        given:
        def result = run(schema, options)

        when:
        def compiler = options.language() == Language.GROOVY ? new GroovyInMemoryCompiler() : new JavaInMemoryCompiler()
        compiler.assertCompiles(result.files())

        then:
        !result.diagnostics().any { it.severity() == Diagnostic.Severity.ERROR }
        def annotationPattern = ~/@Deprecated\s*\(\s*since\s*=\s*"schema"\s*\)/
        def mappedSource = result.files().find { it.content().find(annotationPattern) != null }?.content()
        mappedSource != null
        mappedSource.find(annotationPattern) != null
        mappedSource.contains('No longer supported')
        !site.startsWith('Groovy') || mappedSource.contains('@deprecated No longer supported')
        site != 'Java bean getter' || mappedSource.contains('@Deprecated\n    public void setOldName')

        where:
        site                         | schema                                                                                                  | options
        'Java interface accessor'    | '''interface Node { oldName: String @deprecated } type Item implements Node { oldName: String } type Query { item: Item }''' | base().directiveAnnotations([deprecated: JAVA_DEPRECATED_ANNOTATION]).build()
        'Java bean getter'           | 'type Item { oldName: String @deprecated } type Query { item: Item }'                                  | base().modelStyle(ModelStyle.BEAN).directiveAnnotations([deprecated: JAVA_DEPRECATED_ANNOTATION]).build()
        'Java record component'      | 'type Item { oldName: String @deprecated } type Query { item: Item }'                                  | base().directiveAnnotations([deprecated: JAVA_DEPRECATED_ANNOTATION]).build()
        'Java input record component'| 'input Filter { oldName: String @deprecated } type Query { search(filter: Filter): String }'          | base().directiveAnnotations([deprecated: JAVA_DEPRECATED_ANNOTATION]).build()
        'Groovy interface accessor'  | '''interface Node { oldName: String @deprecated } type Item implements Node { oldName: String } type Query { item: Item }''' | base().language(Language.GROOVY).directiveAnnotations([deprecated: JAVA_DEPRECATED_ANNOTATION]).build()
        'Groovy model property'      | 'type Item { oldName: String @deprecated } type Query { item: Item }'                                  | base().language(Language.GROOVY).directiveAnnotations([deprecated: JAVA_DEPRECATED_ANNOTATION]).build()
        'Groovy input property'      | 'input Filter { oldName: String @deprecated } type Query { search(filter: Filter): String }'          | base().language(Language.GROOVY).directiveAnnotations([deprecated: JAVA_DEPRECATED_ANNOTATION]).build()
    }

    def "the built-in Kotlin deprecation mapping compiles on a resolver argument"() {
        given:
        def result = run(ARGUMENT_SCHEMA, base().language(Language.KOTLIN).directiveAnnotations([deprecated: KOTLIN_DEPRECATED_ANNOTATION]).build())

        when:
        KOTLIN.assertCompiles('resolver-argument')

        then:
        !result.diagnostics().any { it.severity() == Diagnostic.Severity.ERROR }
        def resolver = result.files().find { it.path().endsWith('LookupQueryResolver.kt') }
        resolver.content().contains('@param value Use another value')
    }

    @Unroll
    def "the built-in Kotlin deprecation mapping compiles on a #target property"() {
        given:
        def options = base().language(Language.KOTLIN).directiveAnnotations([deprecated: KOTLIN_DEPRECATED_ANNOTATION]).build()
        def result = run(schema, options)
        def model = result.files().find { it.path().endsWith(modelFile) }
        assert model?.content()?.contains('@property oldName Deprecated: Use another value')
        assert model?.content()?.contains('@Deprecated("Mapped: Use another value")')

        when:
        KOTLIN.assertCompiles(batchCase)

        then:
        !result.diagnostics().any { it.severity() == Diagnostic.Severity.ERROR }

        where:
        target          | schema            | modelFile  | batchCase
        'output model'  | OUTPUT_MODEL_SCHEMA | 'Item.kt'   | 'output-model'
        'input model'   | INPUT_MODEL_SCHEMA  | 'Filter.kt' | 'input-model'
    }

    def "an unknown placeholder fails with a diagnostic that names the option and the schema location"() {
        when:
        def result = run(base().directiveAnnotations([auth: 'com.example.Secured("{{missing}}")']).build())

        then:
        result.files().empty
        def error = result.diagnostics().find { it.code() == Diagnostic.UNKNOWN_ANNOTATION_PLACEHOLDER }
        error.optionName() == 'directiveAnnotations.auth'
        error.message().contains('{{missing}}')
        error.origin().path() == 'schema.graphqls'
    }

    def "a placeholder of an argument that one use omits fails at that use"() {
        when:
        def result = run(base().directiveAnnotations([auth: 'com.example.Secured({{level}})']).build())

        then:
        result.diagnostics().findAll { it.code() == Diagnostic.UNKNOWN_ANNOTATION_PLACEHOLDER }.size() == 2
    }

    def "a directive that no element applies is a warning"() {
        when:
        def result = run(base().directiveAnnotations([unused: 'com.example.Audited']).build())

        then:
        result.diagnostics().find { it.code() == Diagnostic.UNUSED_DIRECTIVE_ANNOTATION }.optionName() == 'directiveAnnotations.unused'
        !result.files().empty
    }

    static final String INPUT_GUARD_SCHEMA = 'directive @admin on INPUT_FIELD_DEFINITION\n\n' +
            'input ProbeInput {\n  secret: String @admin\n}\n\ntype Query {\n  probe(filter: ProbeInput): String\n}\n'

    @Unroll
    def "a security annotation on an input field is reported in #name output"() {
        when:
        def result = run(INPUT_GUARD_SCHEMA, base().language(language).modelStyle(style)
                .directiveAnnotations([admin: annotation]).build())
        def found = result.diagnostics().findAll { it.code() == Diagnostic.UNENFORCED_INPUT_GUARD }

        then:
        found.size() == 1
        found[0].severity() == Diagnostic.Severity.WARNING
        found[0].optionName() == 'directiveAnnotations.admin'
        found[0].message().contains('@admin')
        found[0].message().contains('ProbeInput.secret')
        found[0].message().contains('input fields are not guarded')
        found[0].origin().path() == 'schema.graphqls'
        !result.diagnostics().any { it.code() == Diagnostic.UNUSED_DIRECTIVE_ANNOTATION }

        where:
        name          | language        | style             | annotation
        'Java record' | Language.JAVA   | ModelStyle.RECORD | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Java bean'   | Language.JAVA   | ModelStyle.BEAN   | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Kotlin'      | Language.KOTLIN | ModelStyle.RECORD | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Groovy'      | Language.GROOVY | ModelStyle.RECORD | 'jakarta.annotation.security.RolesAllowed("ADMIN")'
    }

    @Unroll
    def "#name on an input field is not reported as an unenforced guard"() {
        when:
        def result = run(schema, base().directiveAnnotations([admin: annotation]).build())

        then:
        !result.diagnostics().any { it.code() == Diagnostic.UNENFORCED_INPUT_GUARD }

        where:
        name                                       | schema                                                                         | annotation
        'a non-security annotation'                | INPUT_GUARD_SCHEMA                                                             | 'com.example.Audited'
        'a security annotation on an object field' | 'directive @admin on FIELD_DEFINITION\ntype Query { probe: String @admin }\n' | 'io.micronaut.security.annotation.Secured("ADMIN")'
    }

    static final String OBJECT_GUARD_SCHEMA = 'directive @admin on OBJECT | FIELD_DEFINITION | INPUT_OBJECT\n\n' +
            'type Typed @admin {\n  id: ID\n  secret: String\n}\n\ntype Query {\n  typed: Typed\n}\n'

    @Unroll
    def "a security annotation on an object type is reported in #name output"() {
        when:
        def result = run(OBJECT_GUARD_SCHEMA, base().language(language).modelStyle(style)
                .directiveAnnotations([admin: annotation]).build())
        def found = result.diagnostics().findAll { it.code() == Diagnostic.UNENFORCED_TYPE_GUARD }

        then:
        found.size() == 1
        found[0].severity() == Diagnostic.Severity.WARNING
        found[0].optionName() == 'directiveAnnotations.admin'
        found[0].message().contains('@admin')
        found[0].message().contains('the object type Typed')
        found[0].message().contains('does not guard the fields of Typed')
        found[0].message().contains('Put the directive on each field')
        found[0].origin().path() == 'schema.graphqls'
        !result.diagnostics().any { it.code() == Diagnostic.UNENFORCED_INPUT_GUARD }
        !result.diagnostics().any { it.code() == Diagnostic.UNUSED_DIRECTIVE_ANNOTATION }

        where:
        name          | language        | style             | annotation
        'Java record' | Language.JAVA   | ModelStyle.RECORD | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Java bean'   | Language.JAVA   | ModelStyle.BEAN   | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Kotlin'      | Language.KOTLIN | ModelStyle.RECORD | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Groovy'      | Language.GROOVY | ModelStyle.RECORD | 'jakarta.annotation.security.RolesAllowed("ADMIN")'
    }

    @Unroll
    def "#name reports an unenforced type guard on an object type that interfaceTypes binds"() {
        when:
        def result = run(OBJECT_GUARD_SCHEMA, base().language(language).modelStyle(style)
                .interfaceTypes(['Typed']).directiveAnnotations([admin: annotation]).build())
        def found = result.diagnostics().findAll { it.code() == Diagnostic.UNENFORCED_TYPE_GUARD }

        then:
        found.size() == 1
        found[0].severity() == Diagnostic.Severity.WARNING
        found[0].optionName() == 'directiveAnnotations.admin'
        found[0].message().contains('@admin')
        found[0].message().contains('the object type Typed')
        found[0].message().contains('does not guard the fields of Typed')
        found[0].origin().path() == 'schema.graphqls'

        where:
        name          | language        | style             | annotation
        'Java record' | Language.JAVA   | ModelStyle.RECORD | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Java bean'   | Language.JAVA   | ModelStyle.BEAN   | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Kotlin'      | Language.KOTLIN | ModelStyle.RECORD | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Kotlin bean' | Language.KOTLIN | ModelStyle.BEAN   | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'Groovy'      | Language.GROOVY | ModelStyle.RECORD | 'jakarta.annotation.security.RolesAllowed("ADMIN")'
    }

    def "the type-level guard is still reported when every field of the object type carries the guard too"() {
        when:
        def result = run('directive @admin on OBJECT | FIELD_DEFINITION\n' +
                'type Typed @admin {\n  id: ID @admin\n  secret: String @admin\n}\n\ntype Query {\n  typed: Typed\n}\n',
                base().directiveAnnotations([admin: 'io.micronaut.security.annotation.Secured("ADMIN")']).build())
        def found = result.diagnostics().findAll { it.code() == Diagnostic.UNENFORCED_TYPE_GUARD }

        then:
        found.size() == 1
        found[0].message().contains('the object type Typed')
        found[0].origin().path() == 'schema.graphqls'
    }

    @Unroll
    def "#name does not report an unenforced type guard"() {
        when:
        def result = run(schema, base().directiveAnnotations([admin: annotation]).build())

        then:
        !result.diagnostics().any { it.code() == Diagnostic.UNENFORCED_TYPE_GUARD }

        where:
        name                                       | schema                  | annotation
        'a non-security annotation on an object'   | OBJECT_GUARD_SCHEMA     | 'com.example.Audited'
        'a security annotation on an object field' | 'directive @admin on FIELD_DEFINITION\ntype Typed { secret: String @admin }\ntype Query { typed: Typed }\n' | 'io.micronaut.security.annotation.Secured("ADMIN")'
        'a security annotation on an input type'   | 'directive @admin on INPUT_OBJECT\ninput Filter @admin { secret: String }\ntype Query { search(filter: Filter): String }\n' | 'io.micronaut.security.annotation.Secured("ADMIN")'
    }

    static final String MAPPED_INTERFACE_SCHEMA = 'directive @admin on FIELD_DEFINITION\n' +
            'interface Ext { secret: String @admin }\n' +
            'type Impl implements Ext { secret: String }\n' +
            'type Query { impl: Impl }\n'

    @Unroll
    def "a mapped interface with an annotation-mapped field directive is a warning in #language output"() {
        when:
        def result = run(MAPPED_INTERFACE_SCHEMA, base().language(language).directiveAnnotations([admin: 'com.example.Admin'])
                .typeMappings([Ext: 'com.example.ExtBase']).build())
        def warning = result.diagnostics().find { it.code() == Diagnostic.MAPPED_INTERFACE_DIRECTIVE }

        then:
        warning.severity() == Diagnostic.Severity.WARNING
        warning.message().contains("'Ext'") && warning.message().contains("'Ext.secret'") && warning.message().contains('@admin')
        warning.message().contains('Declare the annotation on the mapped class')
        warning.optionName() == 'typeMappings.Ext'
        result.diagnostics().count { it.code() == Diagnostic.MAPPED_INTERFACE_DIRECTIVE } == 1

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    def "an unmapped interface, or a directive without an annotation mapping, produces no mapped-interface warning"() {
        expect:
        !run(MAPPED_INTERFACE_SCHEMA, base().directiveAnnotations([admin: 'com.example.Admin']).build())
                .diagnostics().any { it.code() == Diagnostic.MAPPED_INTERFACE_DIRECTIVE }
        !run(MAPPED_INTERFACE_SCHEMA, base().typeMappings([Ext: 'com.example.ExtBase']).build())
                .diagnostics().any { it.code() == Diagnostic.MAPPED_INTERFACE_DIRECTIVE }
    }

    static final String ROLE_DIRECTIVE = 'directive @role(name: String) on FIELD_DEFINITION\n'

    @Unroll
    def "#site is the error conflicting-directive-annotations in Groovy output"() {
        when:
        def result = runWith(ROLE_DIRECTIVE + schema + 'type Query { impl: Impl }\n', annotationClasses(), 'com.example.Single')
        def error = result.diagnostics().find { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }

        then:
        error.severity() == Diagnostic.Severity.ERROR
        error.message().contains('Impl.token') && error.message().contains('@role')
        error.message().contains(declarer)
        error.optionName() == 'directiveAnnotations.role'
        result.hasErrors()

        where:
        site                           | declarer | schema
        'two interfaces'               | 'Admin'  | 'interface Admin { token: String @role(name: "A") } interface Staff { token: String @role(name: "B") }\n' +
                'type Impl implements Admin & Staff { token: String }\n'
        'the field and an interface'   | 'Admin'  | 'interface Admin { token: String @role(name: "A") }\n' +
                'type Impl implements Admin { token: String @role(name: "B") }\n'
    }

    @Unroll
    def "#site gives no conflicting-directive-annotations error"() {
        when:
        def result = run(ROLE_DIRECTIVE + schema + 'type Query { impl: Impl }\n',
                base().language(language).directiveAnnotations([role: 'com.example.Role("{{name}}")']).build())

        then:
        !result.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }

        where:
        site                        | language        | schema
        'equal arguments'           | Language.GROOVY | 'interface Admin { token: String @role(name: "A") } interface Staff { token: String @role(name: "A") }\n' +
                'type Impl implements Admin & Staff { token: String }\n'
        'the directive on one side' | Language.GROOVY | 'interface Admin { token: String @role(name: "A") }\n' +
                'type Impl implements Admin { token: String }\n'
        'Java output'               | Language.JAVA   | 'interface Admin { token: String @role(name: "A") } interface Staff { token: String @role(name: "B") }\n' +
                'type Impl implements Admin & Staff { token: String }\n'
    }

    def "a directive that omits a template argument keeps the unknown-annotation-placeholder diagnostic in Groovy output"() {
        when:
        def result = run(ROLE_DIRECTIVE + 'interface Admin { token: String @role(name: "A") }\n'
                + 'type Impl implements Admin { token: String @role }\ntype Plain { id: String @role }\ntype Query { impl: Impl plain: Plain }\n',
                base().language(Language.GROOVY).directiveAnnotations([role: 'com.example.Role("{{name}}")']).build())

        then:
        noExceptionThrown()
        result.diagnostics().any { it.code() == Diagnostic.UNKNOWN_ANNOTATION_PLACEHOLDER }
        !result.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }
    }

    def "differing values of a repeatable annotation are no conflict, and an annotation class that is not found gives no error"() {
        given:
        def schema = ROLE_DIRECTIVE + 'interface Admin { token: String @role(name: "A") } interface Staff { token: String @role(name: "B") }\n' +
                'type Impl implements Admin & Staff { token: String }\ntype Query { impl: Impl }\n'

        when:
        def repeatable = runWith(schema, annotationClasses(), 'com.example.Role')
        def unresolved = runWith(schema, annotationClasses(), 'com.example.Missing')
        def noDependencies = run(schema, base().language(Language.GROOVY).directiveAnnotations([role: 'com.example.Role("{{name}}")']).build())
        def single = runWith(schema, annotationClasses(), 'com.example.Single')

        then:
        !repeatable.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }
        !unresolved.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }
        !noDependencies.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }
        !unresolved.hasErrors() && !noDependencies.hasErrors()
        single.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }
    }

    @Unroll
    def "the annotation '#text' is rejected syntactically"() {
        when:
        def diagnostics = base().modelAnnotations([text]).build().validate()

        then:
        diagnostics.size() == 1
        diagnostics[0].code() == Diagnostic.INVALID_OPTION_VALUE
        diagnostics[0].optionName() == 'modelAnnotations.0'

        where:
        text << ['Audited', '1.Bad', 'com.example.A(', 'com.example.A(x = )', 'com.example.A("x)', 'com.example.A(x, )',
                 'com.example.A({{}})', 'com.example.A({{role}})', 'com.example.A(]', '']
    }

    def "the annotation options need mode SERVER"() {
        expect:
        Options.builder().packageName('com.example').mode(Mode.CLIENT).modelAnnotations(['com.example.A']).build().validate()*.code() ==
                [Diagnostic.INVALID_OPTION_COMBINATION]
    }

    def "a value is escaped inside a string literal and written as it is elsewhere"() {
        expect:
        AnnotationTemplate.parse('a.B("x-{{v}}", n = {{n}})').resolve([v: 'q"\\\n', n: '3']).members*.value() == ['"x-q\\"\\\\\\n"', '3']
    }

    private static List<GeneratedFile> stubs() {
        ['Secured': 'String value();', 'Audited': '', 'Documented': 'String since();', 'Limit': 'int max(); String[] names();'].collect { name, body ->
            new GeneratedFile("com/example/${name}.java", "package com.example;\npublic @interface ${name} { ${body} }\n")
        }
    }

    def "an annotation class nested in another class is looked up by its source name"() {
        given:
        def schema = ROLE_DIRECTIVE + 'interface Admin { token: String @role(name: "A") } interface Staff { token: String @role(name: "B") }\n' +
                'type Impl implements Admin & Staff { token: String }\ntype Query { impl: Impl }\n'

        when:
        def nonRepeatable = runWith(schema, annotationClasses(), 'com.example.Security.Single')
        def repeatable = runWith(schema, annotationClasses(), 'com.example.Security.Tag')

        then:
        nonRepeatable.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }
        !repeatable.diagnostics().any { it.code() == Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS }
    }

    private GenerationResult run(String schema, Options options) {
        GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema)).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
    }

    private GenerationResult run(Options options) {
        GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', SCHEMA)).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
    }

    private Path annotationClasses() {
        def classes = dir.resolve('deps')
        Files.createDirectories(classes)
        def sources = ['Role': '@java.lang.annotation.Repeatable(Roles.class) @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Role { String value(); }',
                       'Roles': '@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Roles { Role[] value(); }',
                       'Single': '@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Single { String value(); }',
                       'Security': 'public class Security {'
                               + ' @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Single { String value(); }'
                               + ' @java.lang.annotation.Repeatable(Tags.class) @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Tag { String value(); }'
                               + ' @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Tags { Tag[] value(); } }']
        sources.each { name, body -> Files.writeString(dir.resolve(name + '.java'), "package com.example; ${body}\n") }
        assert ToolProvider.systemJavaCompiler.run(null, null, null, '-d', classes.toString(),
                *sources.keySet().collect { dir.resolve(it + '.java').toString() }) == 0
        classes
    }

    private GenerationResult runWith(String schema, Path classes, String annotation) {
        GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema)).withOutputDirectory(dir.resolve('out'))
                .withDependencies([classes])
                .withOptions(base().language(Language.GROOVY).directiveAnnotations([role: annotation + '("{{name}}")']).build()).build().generate()
    }

    private List<GeneratedFile> generate(Options options) {
        def result = run(options)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty: result.diagnostics().toString()
        result.files()
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example')
    }

    private static void assertCompiles(List<GeneratedFile> files, Language language) {
        def sources = files + [deprecatedAnnotationStub(language)]
        if (language == Language.JAVA) {
            new JavaInMemoryCompiler().assertCompiles(sources)
        } else if (language == Language.KOTLIN) {
            KOTLIN.assertCompiles('deprecated-schema')
        } else {
            new GroovyInMemoryCompiler().assertCompiles(sources)
        }
    }

    private static GeneratedFile deprecatedAnnotationStub(Language language) {
        if (language == Language.KOTLIN) {
            return new GeneratedFile('com/example/Legacy.kt', 'package com.example\nannotation class Legacy(val value: String)\n')
        }
        if (language == Language.GROOVY) {
            return new GeneratedFile('com/example/Legacy.groovy', 'package com.example\n\n@interface Legacy { String value() }\n')
        }
        new GeneratedFile('com/example/Legacy.java', 'package com.example;\npublic @interface Legacy { String value(); }\n')
    }

    private Path write(String name, String text) {
        Files.writeString(dir.resolve(name), text)
    }
}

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
package io.micronaut.graphql.tools.internal

import graphql.GraphQL
import graphql.introspection.IntrospectionQuery
import graphql.schema.GraphQLSchema
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.SchemaPrinter
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.config.CommentDescriptions
import jakarta.inject.Singleton
import spock.lang.Shared
import spock.lang.Unroll

/**
 * What {@code micronaut.graphql.tools.schema.comment-descriptions} does to the description of a definition that has
 * no {@code """} description, for every element kind that carries one. The descriptions are read the way a client
 * reads them: through introspection.
 */
class CommentDescriptionsSpec extends AbstractSpec {

    static final String SPEC_NAME = 'CommentDescriptionsSpec'
    static final String KEY = 'micronaut.graphql.tools.schema.comment-descriptions'

    // The comment that has every line the modes read differently: a "##" line, trailing spaces (two after "one") and
    // shared indentation (one space after the "#" on "one", three on "two").
    static final String RAW_MESSY = '# marker\n one  \n   two'
    static final String TRIMMED_MESSY = 'one\n  two'

    static String messy(String indent) {
        ['## marker', '# one  ', '#   two'].collect { indent + it }.join('\n') + '\n' + indent
    }

    // Every element kind that carries a description, each with the messy comment. The scalar is the exception below.
    static final String SDL = """
${messy('')}schema {
  query: Query
}

${messy('')}directive @tag(
  ${messy('  ')}name: String
) on FIELD_DEFINITION | OBJECT

${messy('')}scalar Stamp

${messy('')}interface Node {
  ${messy('  ')}id: ID
}

${messy('')}type Query implements Node {
  id: ID
  ${messy('  ')}hello(
    ${messy('    ')}name: String
  ): String
  ${messy('  ')}search: Result
  level: Level
  stamp: Stamp
  cases: Cases
  filtered(filter: Filter): String
}

${messy('')}union Result = Query | Cases

${messy('')}enum Level {
  ${messy('  ')}LOW
  HIGH
}

${messy('')}input Filter {
  ${messy('  ')}text: String
}

# the comment of the extension itself
extend type Query {
  ${messy('  ')}more: String
}

type Cases {
  # A tidy line.
  tidy: String
  # above
  #
  # below
  blankMiddle: String
  #
  # text
  #
  blankEnds: String
  ## only the marker
  onlyMarker: String
  \"\"\"sdl wins\"\"\"
  # ignored
  both: String
  plain: String
}
"""

    static final List<String> MESSY_COORDINATES = [
            'schema', '@tag', '@tag(name)', 'Node', 'Node.id', 'Query', 'Query.hello', 'Query.hello(name)',
            'Query.search', 'Query.more', 'Result', 'Level', 'Level.LOW', 'Filter', 'Filter.text',
    ]

    @Shared GraphQLSchema raw
    @Shared GraphQLSchema trimmed
    @Shared GraphQLSchema none

    def setupSpec() {
        raw = generate(CommentDescriptions.RAW)
        trimmed = generate(CommentDescriptions.TRIMMED)
        none = generate(CommentDescriptions.NONE)
    }

    private static GraphQLSchema generate(CommentDescriptions mode) {
        SchemaDescriptions.generate(new SchemaParser().parse(SDL), RuntimeWiring.MOCKED_WIRING, mode)
    }

    /** The description of every coordinate of the schema, as a client reads it through introspection. */
    static Map<String, String> introspect(GraphQLSchema schema) {
        def result = GraphQL.newGraphQL(schema).build().execute('''{
          __schema {
            description
            directives { name description args { name description } }
            types {
              kind name description
              fields(includeDeprecated: true) { name description args { name description } }
              inputFields { name description }
              enumValues(includeDeprecated: true) { name description }
            }
          }
        }''')
        assert result.errors.empty, result.errors.toString()
        Map<String, Object> introspection = result.data.__schema
        Map<String, String> found = [schema: introspection.description]
        introspection.directives.findAll { it.name == 'tag' }.each { d ->
            found['@tag'] = d.description
            d.args.each { found["@tag(${it.name})".toString()] = it.description }
        }
        introspection.types.findAll { !it.name.startsWith('__') && !(it.name in ['String', 'Boolean', 'ID', 'Int', 'Float']) }.each { t ->
            found[t.name] = t.description
            t.fields?.each { f ->
                found["${t.name}.${f.name}".toString()] = f.description
                f.args.each { found["${t.name}.${f.name}(${it.name})".toString()] = it.description }
            }
            t.inputFields?.each { found["${t.name}.${it.name}".toString()] = it.description }
            t.enumValues?.each { found["${t.name}.${it.name}".toString()] = it.description }
        }
        found
    }

    private static Map<String, String> descriptionsOf(GraphQLSchema schema, Collection<String> coordinates) {
        Map<String, String> all = introspect(schema)
        coordinates.collectEntries { [(it): all[it]] }
    }

    /** The full introspection of the schema with every description removed. */
    private static Object withoutDescriptions(GraphQLSchema schema) {
        def result = GraphQL.newGraphQL(schema).build().execute(IntrospectionQuery.INTROSPECTION_QUERY)
        assert result.errors.empty, result.errors.toString()
        strip(result.data)
    }

    private static Object strip(Object node) {
        if (node instanceof Map) {
            return node.findAll { it.key != 'description' }.collectEntries { [(it.key): strip(it.value)] }
        }
        node instanceof List ? node.collect { strip(it) } : node
    }

    def "raw serves the comment lines as graphql-java reads them, for every element kind"() {
        expect:
        descriptionsOf(raw, MESSY_COORDINATES).size() == MESSY_COORDINATES.size()
        descriptionsOf(raw, MESSY_COORDINATES).findAll { it.value != RAW_MESSY } == [:]
    }

    def "trimmed serves the graphql-java-tools text for every element kind"() {
        expect:
        descriptionsOf(trimmed, MESSY_COORDINATES).size() == MESSY_COORDINATES.size()
        descriptionsOf(trimmed, MESSY_COORDINATES).findAll { it.value != TRIMMED_MESSY } == [:]
    }

    def "none serves no description from a comment, for every element kind"() {
        expect:
        descriptionsOf(none, MESSY_COORDINATES).size() == MESSY_COORDINATES.size()
        descriptionsOf(none, MESSY_COORDINATES).findAll { it.value != null } == [:]
    }

    @Unroll
    def "the comment of #coordinate gives #expected in the three modes"() {
        expect:
        introspect(raw)[coordinate] == expected.raw
        introspect(trimmed)[coordinate] == expected.trimmed
        introspect(none)[coordinate] == expected.none

        where:
        coordinate          || expected
        'Cases.tidy'        || [raw: ' A tidy line.', trimmed: 'A tidy line.', none: null]
        // a blank "#" line: graphql-java discards the lines above it, graphql-java-tools keeps it as an empty line
        'Cases.blankMiddle' || [raw: ' below', trimmed: 'above\n\nbelow', none: null]
        // a blank first and a blank last line go, as Kotlin's trimIndent does; raw has nothing after the last blank line
        'Cases.blankEnds'   || [raw: null, trimmed: 'text', none: null]
        'Cases.onlyMarker'  || [raw: '# only the marker', trimmed: null, none: null]
        // a description with the triple quotes wins in every mode and is never trimmed or dropped
        'Cases.both'        || [raw: 'sdl wins', trimmed: 'sdl wins', none: 'sdl wins']
        'Cases.plain'       || [raw: null, trimmed: null, none: null]
    }

    def "trimmed counts a no-break space as whitespace, as Kotlin does"() {
        given:
        def comments = [' \u00A0indented\u00A0', ' \u00A0 more'].collect { new graphql.language.Comment(it, null) }

        expect:
        SchemaDescriptions.trim(comments) == 'indented\n more'
        SchemaDescriptions.trim([new graphql.language.Comment('\u00A0', null)]) == null
    }

    def "every mode keeps the schema's own definition of a standard scalar, as raw does"() {
        given:
        def sdl = '''
directive @marked on SCALAR
# the scalar of text
scalar String @marked
type Query { name: String }
'''

        expect: 'the directive wiring sees the same scalars, and the printed schema keeps the definition, in every mode'
        def seen = CommentDescriptions.values().collectEntries { mode ->
            List<String> scalars = []
            def wiring = RuntimeWiring.newRuntimeWiring().directive('marked', new graphql.schema.idl.SchemaDirectiveWiring() {
                @Override
                graphql.schema.GraphQLScalarType onScalar(graphql.schema.idl.SchemaDirectiveWiringEnvironment<graphql.schema.GraphQLScalarType> env) {
                    scalars << env.element.name
                    env.element
                }
            }).build()
            GraphQLSchema schema = SchemaDescriptions.generate(new SchemaParser().parse(sdl), wiring, mode)
            [(mode): [scalars, schema.getType('String').getAppliedDirective('marked') != null]]
        }
        seen[CommentDescriptions.TRIMMED] == seen[CommentDescriptions.RAW]
        seen[CommentDescriptions.NONE] == seen[CommentDescriptions.RAW]
    }

    def "a custom scalar takes its description from the scalar the wiring provides, so no mode reads its comment"() {
        expect:
        [raw, trimmed, none].collect { introspect(it)['Stamp'] }.unique() == [''] // the mocked scalar of the wiring has the empty description
    }

    def "a comment before an extension is not a description of the type, in any mode"() {
        expect: 'Query has its own comment, and the comment of the extension (which is not in the text) changes nothing'
        introspect(raw)['Query'] == RAW_MESSY
        introspect(trimmed)['Query'] == TRIMMED_MESSY
        introspect(none)['Query'] == null
        introspect(raw)['Query.more'] == RAW_MESSY
    }

    def "trimmed and none change the descriptions only: the rest of the schema is the same as raw"() {
        expect:
        withoutDescriptions(trimmed) == withoutDescriptions(raw)
        withoutDescriptions(none) == withoutDescriptions(raw)
    }

    def "raw is what graphql-java generates by default"() {
        given:
        def untouched = new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(SDL), RuntimeWiring.MOCKED_WIRING)
        def printer = new SchemaPrinter(SchemaPrinter.Options.defaultOptions().includeDirectives(true))

        expect:
        printer.print(raw) == printer.print(untouched)
        introspect(raw) == introspect(untouched)
    }

    def "the source registry is not changed by the trimmed mode"() {
        given:
        def registry = new SchemaParser().parse(SDL)

        when:
        SchemaDescriptions.generate(registry, RuntimeWiring.MOCKED_WIRING, CommentDescriptions.TRIMMED)

        then:
        registry.getType('Query').get().description == null
        registry.getType('Query').get().comments.size() == 3
    }

    // The same through the key, on a started application context. The "hello" comment has three trailing spaces.

    static final String APP_SCHEMA = """
type Query {
  ## marker
  # the hello${' ' * 3}
  #   indented
  hello: String
}
"""

    @Unroll
    def "the key #config gives #expected to a started application"() {
        when:
        startContext(APP_SCHEMA, SPEC_NAME, config)
        def description = applicationContext.getBean(GraphQLSchema).getObjectType('Query').getFieldDefinition('hello').description

        then:
        description == expected

        where:
        config               || expected
        [:]                  || '# marker\n the hello   \n   indented'
        [(KEY): 'raw']       || '# marker\n the hello   \n   indented'
        [(KEY): 'trimmed']   || 'the hello\n  indented'
        [(KEY): 'none']      || null
    }

    def "an unknown value fails the startup"() {
        when:
        startContext(APP_SCHEMA, SPEC_NAME, [(KEY): 'sloppy'])
        applicationContext.getBean(GraphQLSchema)

        then:
        thrown(RuntimeException)
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String hello() {
            return 'hello'
        }
    }
}

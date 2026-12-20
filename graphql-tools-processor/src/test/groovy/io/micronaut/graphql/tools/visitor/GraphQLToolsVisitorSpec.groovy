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
package io.micronaut.graphql.tools.visitor

import io.micronaut.graphql.tools.binding.internal.finding.Finding
import io.micronaut.graphql.tools.binding.internal.rules.InputBindingFindings
import io.micronaut.inject.ast.ClassElement
import io.micronaut.inject.visitor.VisitorContext
import spock.lang.Specification

/**
 * The visitor under javac: what it reports for a class, how it reads the supertypes of a class and what it leaves to the
 * startup. The options and the failure modes of the compilation are in {@link ProcessorOptionsSpec}.
 */
class GraphQLToolsVisitorSpec extends Specification {

    static final String SCHEMA = '''\
type Query {
  book(id: ID!): Book
  books(genre: String): [Book!]!
  ping: String
  version: String
  search(term: String!, limit: Int): String
}
type Orphan {
  id: ID
}
type Mutation {
  save(title: String!): Book
  ping: String
}
type Book {
  id: ID!
  title(upper: Boolean): String
}
'''

    static final String HEADER = '''
package example;
import io.micronaut.graphql.tools.annotation.*;
import java.util.*;
import java.util.concurrent.CompletionStage;
import graphql.schema.DataFetchingEnvironment;
'''

    private static JavaParserCompilation compilation(String... bodies) {
        def compilation = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
        bodies.each { String body ->
            def name = (body =~ /(?:class|interface)\s+(\w+)/)[0][1]
            compilation.source('example.' + name, HEADER + body)
        }
        return compilation
    }

    private static VisitorCompilation.Result sharedInputCompilation(boolean reverse) {
        Map<String, String> sources = [
                'example.Dto'        : HEADER + '''
@GraphQLInput
public class Dto {
    private String name;
    private Integer id;
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
}''',
                'example.Query'      : HEADER + '''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class Query {
    public String create(Dto input) { return input.getName(); }
}''',
                'example.RenameQuery': HEADER + '''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class RenameQuery {
    public String rename(Dto input) { return input.getName(); }
}'''
        ]
        List<String> names = reverse ? sources.keySet().toList().reverse() : sources.keySet().toList()
        def compilation = new JavaParserCompilation().schema('schema.graphqls', '''\
schema { query: Query }
type Query {
  create(input: CreateInput!): String
  rename(input: RenameInput!): String
}
input CreateInput { name: String! }
input RenameInput { id: Int! name: String! mutatedExtra: String! }
''')
        names.each { compilation.source(it, sources.get(it)) }
        return compilation.compile()
    }

    private static VisitorCompilation.Result typeResolverCompilation(boolean explicitCoordinate) {
        String coordinate = explicitCoordinate ? '@GraphQLSchemaCoordinate("Book.author")' : ''
        return new JavaParserCompilation().schema('schema.graphqls', '''\
schema { query: Query }
type Query { book: Book }
type Book { author: String! }
''').source('example.Book', HEADER + '''
@GraphQLType(name = "Book")
public class Book { }''').source('example.BookResolver', HEADER + """
@jakarta.inject.Singleton
@GraphQLTypeResolver(Book.class)
public class BookResolver {
    ${coordinate}
    public Optional<String> author(Book book) { return Optional.empty(); }
}""").compile()
    }

    def "shared input ownership is independent of resolver visitation order and only uses the same Java class"() {
        given:
        def warning = new InputBindingFindings.UnmappedInputProperty(
                Finding.of('unmapped-input-property', 'CreateInput.id', 'id is unmapped'), 'example.Dto')
        def create = new InputBindingFindings.InputUse('example.Dto', 'CreateInput', 'Query.create',
                'example.Query#create(example.Dto)', ['name'], true)
        def partialRename = new InputBindingFindings.InputUse('example.Dto', 'RenameInput', 'Query.rename',
                'example.RenameQuery#rename(example.Dto)', ['id', 'name', 'mutatedExtra'], false)
        def unrelated = new InputBindingFindings.InputUse('example.OtherDto', 'RenameInput', 'Query.rename',
                'example.RenameQuery#rename(example.OtherDto)', ['id', 'name'], true)

        expect:
        !GraphQLToolsVisitor.shouldReportUnmappedInput(warning, [create, partialRename])
        !GraphQLToolsVisitor.shouldReportUnmappedInput(warning, [partialRename, create])
        GraphQLToolsVisitor.shouldReportUnmappedInput(warning, [create, unrelated])
        GraphQLToolsVisitor.shouldReportUnmappedInput(warning, [create])
        !GraphQLToolsVisitor.shouldReportUnmappedInput(warning, [create,
                new InputBindingFindings.InputUse('example.Dto', 'RenameInput', 'Query.rename',
                        'example.RenameQuery#rename(example.Dto)', ['id', 'name'], true)])
    }

    def "a partial shared input use does not misattribute an unmapped property to the other resolver field"() {
        when:
        def forward = sharedInputCompilation(false)
        def reverse = sharedInputCompilation(true)

        then:
        forward.success
        forward.findings.findAll { it.startsWith('[unmapped-input-property]') }.empty
        reverse.success
        reverse.findings.findAll { it.startsWith('[unmapped-input-property]') }.empty
    }

    def "an inferred type resolver coordinate warns because the schema mapping dictionary can override its source class"() {
        when:
        def inferred = typeResolverCompilation(false)
        def explicit = typeResolverCompilation(true)

        then:
        inferred.success
        inferred.errors.empty
        inferred.warnings.size() == 1
        inferred.warnings[0].readLines().first() == '[unsupported-return-type] Book.author: the return type of ' +
                'example.BookResolver#author(example.Book) cannot be bound to Book.author: java.util.Optional is only ' +
                'allowed for a nullable GraphQL type, the field type is String!. Fix: make the GraphQL field type ' +
                "nullable (remove the trailing '!'), or return the value itself instead of an Optional here; a runtime " +
                'SchemaMappingDictionary can map the source class to another GraphQL object type, which a compile-time ' +
                'check of one class cannot see, so this is a warning and the startup decides.'
        inferred.warnings[0].readLines().last().endsWith('schema.graphqls:3:13')
        !explicit.success
        explicit.findings == ['[unsupported-return-type] Book.author']
        explicit.warnings.empty
    }

    private static VisitorCompilation.Result contractCompilation(List<String> order, String userAnnotation) {
        Map<String, String> sources = [
                'example.Node'        : HEADER + '''
@GraphQLType
public interface Node { String getId(); }''',
                'example.User'        : HEADER + userAnnotation + '''
public class User implements Node {
    public String getId() { return "7"; }
    public String getName() { return "ann"; }
}''',
                'example.NodeResolver': HEADER + '''
@jakarta.inject.Singleton
@GraphQLTypeResolver(Node.class)
public class NodeResolver {
    public String name(Node node) { return "user-" + node.getId(); }
}'''
        ]
        def compilation = new JavaParserCompilation().schema('schema.graphqls', '''\
type Query { node: Node }
interface Node { id: ID! }
type User implements Node { id: ID! name: String! }
''')
        order.each { compilation.source('example.' + it, sources.get('example.' + it)) }
        return compilation.compile()
    }

    def "a method of an interface contract that matches only a field of an implementing type is one note and the build passes"() {
        when:
        def result = contractCompilation(['Node', 'NodeResolver'], '')

        then:
        result.success
        result.errors.empty
        result.warnings.empty
        result.findingNotes.size() == 1
        result.findingNotes[0].startsWith('[unbound-resolver-method] example.NodeResolver#name(example.Node): ')
        result.findingNotes[0].contains('so this is a note and the startup decides')
    }

    def "an implementation annotated with the contract in the same compilation drops the warning, whatever the visit order"() {
        expect:
        order.with { contractCompilation(it, '@GraphQLType(value = Node.class, name = "User")') }.with {
            it.success && it.findingNotes.empty && it.warnings.empty && it.errors.empty
        }

        where:
        order << [['Node', 'User', 'NodeResolver'], ['NodeResolver', 'User', 'Node'], ['User', 'NodeResolver', 'Node']]
    }

    def "an implementation without the contract value does not drop the note"() {
        when:
        def result = contractCompilation(['User', 'NodeResolver', 'Node'], '@GraphQLType(name = "User")')

        then:
        result.success
        result.findingNotes.size() == 1
        result.findingNotes[0].startsWith('[unbound-resolver-method] example.NodeResolver#name(example.Node): ')
    }

    def "a resolver method that binds no field of a root type is unbound, and the error carries a fix"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String book(String id) { return id; }
    public String stray(String x) { return x; }
}''').compile()

        then:
        !result.success
        result.findings == ['[unbound-resolver-method] example.QueryResolver#stray(java.lang.String)']
        result.errorFor('[unbound-resolver-method]').getMessage(Locale.ROOT).contains('fix: ')
    }

    def "the hatches: @GraphQLIgnore, a lifecycle method, a private method, a static method and an Object method"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String version() { return "1"; }
    @GraphQLIgnore public String helper() { return ""; }
    @jakarta.annotation.PreDestroy public void close() { }
    private String hidden() { return ""; }
    public static String util() { return ""; }
    @Override public String toString() { return "q"; }
}''').compile()

        then:
        result.success
        result.findings == []
    }

    def "a package-private method of a resolver bean is an unbound resolver method, as at startup"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String version() { return "1"; }
    String packagePrivate() { return ""; }
}''').compile()

        then:
        !result.success
        result.findings == ['[unbound-resolver-method] example.QueryResolver#packagePrivate()']
    }

    def "a parameter that binds no argument is reported with the coordinate, the schema location and the member"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String books(int limit) { return ""; }
}''').compile()
        def message = result.errorFor('[argument-mismatch]').getMessage(Locale.ROOT)

        then:
        result.findings == ['[argument-mismatch] Query.books']
        message.contains('the parameter limit binds no argument of Query.books (arguments: genre)')
        message.contains('at example.QueryResolver#books(int)')
        message.contains("schema ${result.schemaDir}/schema.graphqls:3:3")
        result.errorFor('[argument-mismatch]').lineNumber > 0
    }

    def "the arguments are matched by name and by @GraphQLArgument, not by position"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String books(String genre, DataFetchingEnvironment environment) { return genre; }
    public String book(@GraphQLArgument("id") String key) { return key; }
}''').compile()

        then:
        result.success
    }

    def "reordered parameters of different types are accepted; a duplicate binding and a missing parameter are rejected"() {
        when:
        def reordered = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String search(Integer limit, String term) { return term; }
}''').compile()
        def duplicate = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String search(String term, @GraphQLArgument("term") String other) { return term; }
}''').compile()
        def missing = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String search(String term) { return term; }
}''').compile()

        then:
        reordered.success
        duplicate.findings == ['[argument-mismatch] Query.search']
        duplicate.errors[0].contains('two parameters bind the argument term of Query.search')
        missing.findings == ['[argument-mismatch] Query.search']
        missing.errors[0].contains('fewer parameters than the field needs: 1 found, 2 required')
        missing.errors[0].contains('fix: declare it as search(String term, Int limit)')
    }

    def "the return type is checked against the field, after the arguments"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public CompletionStage<CompletionStage<String>> version() { return null; }
    public Optional<String> book(String id) { return null; }
}''').compile()

        then:
        result.findings == ['[unsupported-return-type] Query.version']
    }

    def "a root method that binds fields of several operation types is reported once; a coordinate settles it"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class Operations {
    public String ping() { return ""; }
}''').compile()
        def settled = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class Operations {
    @GraphQLSchemaCoordinate("Query.ping") public String ping() { return ""; }
}''').compile()

        then:
        result.findings == ['[root-method-several-operations] example.Operations#ping()']
        result.errorFor('[root-method-several-operations]').getMessage(Locale.ROOT).contains('Mutation.ping, Query.ping')
        settled.success
    }

    def "a coordinate binds a method with another name, and its arguments are checked against the field it names"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    @GraphQLSchemaCoordinate("Query.books") public String fetch(int limit) { return ""; }
    @GraphQLSchemaCoordinate("Query.version") public String release() { return "1"; }
}''').compile()

        then:
        result.findings == ['[argument-mismatch] Query.books']
    }

    def "with the accessor prefixes option a getX method binds the field x and is checked; without it nothing is reported for it"() {
        given:
        def body = '''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String getBooks(int limit) { return ""; }
    public String getVersion() { return "1"; }
}'''

        when:
        def on = compilation(body).option(ProcessorOptions.ACCESSOR_PREFIXES, 'true').compile()
        def off = compilation(body).compile()

        then:
        on.findings == ['[argument-mismatch] Query.books']
        off.success
        off.findings == []
    }

    def "a method that no prefix could bind is unbound whether or not the prefixes are on"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String getStray() { return ""; }
}''').option(ProcessorOptions.ACCESSOR_PREFIXES, 'true').compile()

        then:
        result.findings == ['[unbound-resolver-method] example.QueryResolver#getStray()']
    }

    def "a coordinate that does not fit the schema is reported with the coordinate it declares"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    @GraphQLSchemaCoordinate("Missing.field") public String field() { return ""; }
    @GraphQLSchemaCoordinate("Query.nowhere") public String other() { return ""; }
}''').compile()

        then:
        result.findings == ['[unknown-schema-coordinate] Missing.field', '[unknown-schema-coordinate] Query.nowhere']
    }

    def "the contract methods include the methods a contract inherits and those of an annotated contract beside a marker contract"() {
        when:
        def result = compilation('''
public interface Named {
    String ping(String extra);
}''', '''
public interface QueryContract extends io.micronaut.graphql.tools.resolver.QueryResolver, Named {
    String version();
}''', '''
@GraphQLRootResolver
public interface SearchContract {
    String search(Integer term);
}''', '''
@jakarta.inject.Singleton
public class Implementation implements QueryContract, SearchContract {
    public String ping(String extra) { return ""; }
    public String version() { return ""; }
    public String search(Integer term) { return ""; }
    public String stray() { return ""; }
}''').compile()

        then:
        // the inherited and the annotated contract methods are checked, the helper is not
        result.findings.sort() == ['[argument-mismatch] Query.ping', '[argument-mismatch] Query.search']
    }

    def "a type resolver is checked through its contract: the source parameter and the arguments"() {
        when:
        def result = compilation('''
public class BookModel { }''', '''
@jakarta.inject.Singleton
@GraphQLTypeResolver(BookModel.class)
public class BookResolver {
    @GraphQLSchemaCoordinate("Book.title") public String title(String other, Boolean upper) { return ""; }
}''', '''
@jakarta.inject.Singleton
@GraphQLTypeResolver(BookModel.class)
public class OtherResolver {
    public String title(BookModel book, Boolean upper) { return ""; }
    public String stray(BookModel book) { return ""; }
}''').compile()

        then:
        result.findings.sort() == ['[invalid-source-parameter] Book.title', '[unbound-resolver-method] example.OtherResolver#stray(example.BookModel)']
    }

    def "the annotations of a supertype make a subclass a resolver; an abstract class is checked through its concrete subclass"() {
        when:
        def result = compilation('''
@GraphQLRootResolver
public abstract class BaseQuery {
    public String stray() { return ""; }
}''', '''
@GraphQLRootResolver
public interface Contract {
    String stray2();
}''').compile()
        def concrete = compilation('''
@GraphQLRootResolver
public abstract class BaseQuery {
    public String stray() { return ""; }
}''', '''
@jakarta.inject.Singleton
public class Query extends BaseQuery {
    public String book(String id) { return id; }
}''', '''
@GraphQLRootResolver
public interface Contract {
    String stray2();
}''', '''
@jakarta.inject.Singleton
public class ContractQuery implements Contract {
    public String stray2() { return ""; }
}''').compile()

        then:
        result.success
        concrete.findings.sort() == ['[unbound-resolver-method] example.BaseQuery#stray()', '[unbound-resolver-method] example.ContractQuery#stray2()']
    }

    def "a class that only implements an annotated interface is no bean, so the startup never sees it and it is not checked"() {
        when:
        def result = compilation('''
@GraphQLRootResolver
public interface Contract {
    String stray2();
}''', '''
public class Helper implements Contract {
    public String stray2() { return ""; }
}''').compile()

        then:
        result.success
        result.notes == []
    }

    def "a type variable that a subclass binds is read as the type it is bound to, as the startup reads it"() {
        when:
        def result = compilation('''
public abstract class Base<T> {
    public CompletionStage<T> version() { return null; }
}''', '''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver extends Base<CompletionStage<String>> {
}''').compile()

        then:
        result.findings == ['[unsupported-return-type] Query.version']
    }

    def "a Java method whose name starts with a dollar sign is a resolver method like any other"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String $helper() { return ""; }
}''').compile()

        then:
        result.findings == ['[unbound-resolver-method] example.QueryResolver#$helper()']
    }

    def "an @Introduction interface that is a resolver is a bean, and its abstract methods are checked"() {
        when:
        def result = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
                .source('example.Answering', HEADER + '''
@io.micronaut.aop.Introduction
@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
public @interface Answering { }''')
                .source('example.IntroducedQuery', HEADER + '''
@jakarta.inject.Singleton
@Answering
@GraphQLRootResolver
public interface IntroducedQuery {
    String version();
    String stray();
}''').compile()

        then:
        result.findings == ['[unbound-resolver-method] example.IntroducedQuery#stray()']
    }

    def "a type variable that is bound by itself is read as its bound, not followed for ever: #member"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver<T extends Comparable<T>> {
''' + member + '''
}''').compile()

        then:
        result.findings == []

        where:
        member << [
                'public <E extends Enum<E>> List<E> version() { return null; }',
                'public List<T> books(String genre) { return null; }',
                'public T book(String id) { return null; }',
                'public Map<String, List<? extends Comparable<?>>> version() { return null; }',
        ]
    }

    def "an unreachable type is not a compile-time finding: reachability is whole-program, a check of the startup (#83)"() {
        when:
        def result = compilation('''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String version() { return "1"; }
}''').compile()

        then:
        result.success
    }

    def "a class that no resolver annotation reaches is not checked, and says nothing"() {
        when:
        def result = compilation()
                .source('example.Plain', HEADER + '''
public class Plain {
    public String stray() { return ""; }
}''').compile()

        then:
        result.success
        result.notes == []
    }

    def "a chain of #length input types is walked on the default stack, as the startup binds it with a work stack (#361)"() {
        given: 'one Java class backs every type of the chain, and only the last type has the field of a primitive property, so the walk must reach it to fail'
        def types = (0..<length).collect { int i ->
            "input In${i} { text: String size: Int" + (i < length - 1 ? " next: In${i + 1}" : " count: Int") + " }"
        }.join('\n')

        when:
        def result = new JavaParserCompilation()
                .schema('schema.graphqls', "type Query { search(filter: In0): String }\n" + types)
                .source('example.Link', HEADER + '''
@io.micronaut.core.annotation.Introspected
public class Link {
    private String text;
    private Integer size;
    private Link next;
    private int count;
    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public Integer getSize() { return size; }
    public void setSize(Integer size) { this.size = size; }
    public Link getNext() { return next; }
    public void setNext(Link next) { this.next = next; }
}''')
                .source('example.QueryResolver', HEADER + '''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String search(Link filter) { return ""; }
}''').compile()

        then:
        result.findings == ["[nullable-primitive] In${length - 1}.count".toString()]

        where:
        length << [1000, 5000]
    }

    static final String BOOK_QUERY = '''
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public Book book(String id) { return null; }
}'''

    static final String BOOK = '''
public class Book {
    public String getId() { return "1"; }
}'''

    def "a returned model class that nothing introspects is a warning that names the class and the field"() {
        when:
        def result = compilation(BOOK_QUERY, BOOK).compile()

        then:
        result.success
        result.warnings.size() == 1
        result.warnings.first().startsWith('[class-not-introspected] Query.book: ')
        result.warnings.first().contains('example.Book')
        result.warnings.first().contains('is not introspected')
    }

    def "a class that @GraphQLModels lists is introspected, whichever class the compiler visits first"() {
        expect:
        compilation(BOOK_QUERY, book, models).compile().warnings.empty

        where:
        book                                  | models
        BOOK                                  | '@GraphQLModels(classes = Book.class) public class ZModels { }'
        BOOK                                  | '@GraphQLModels(classes = Book.class) public class AModels { }'
        '@Deprecated ' + BOOK.strip()         | '@GraphQLModels(packages = "example", includedAnnotations = Deprecated.class) public class ZModels { }'
        '@Deprecated ' + BOOK.strip()         | '@GraphQLModels(packages = "example", includedAnnotations = Deprecated.class) public class AModels { }'
    }

    def "a listed package covers the classes that carry a listed annotation and no other"() {
        when:
        def result = compilation(BOOK_QUERY, BOOK, '@GraphQLModels(packages = "example", includedAnnotations = Deprecated.class) public class Models { }').compile()

        then:
        result.success
        result.warnings.any { it.startsWith('[class-not-introspected] Query.book: ') }
    }

    def "a @GraphQLModels that lists nothing is reported, and covers nothing"() {
        when:
        def result = compilation(BOOK_QUERY, BOOK, '@GraphQLModels public class EmptyModels { }').compile()

        then:
        result.success
        result.warnings.any { it.contains('@GraphQLModels on example.EmptyModels lists no class and no package') }
        result.warnings.any { it.startsWith('[class-not-introspected] Query.book: ') }
    }

    static final String FIELDS = HEADER + '''
public class Fields {
    public String a;
    public String b;
    public String c;
}'''

    private static Set<String> propertyNames(VisitorCompilation.Result result, String type) {
        def loader = new URLClassLoader([result.classOutput.toURI().toURL()] as URL[], GraphQLToolsVisitorSpec.classLoader)
        try {
            def introspection = io.micronaut.core.beans.BeanIntrospector.forClassLoader(loader)
                    .findIntrospection(loader.loadClass(type))
            return introspection.get().beanProperties.collect { it.name } as Set<String>
        } finally {
            loader.close()
        }
    }

    def "a declared @Introspected keeps its accessKind, includes and excludes next to @GraphQLModels"() {
        when:
        def result = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
                .source('example.Fields', FIELDS)
                .source('example.Models', HEADER + '''
@GraphQLModels(classes = Fields.class)
@io.micronaut.core.annotation.Introspected(accessKind = io.micronaut.core.annotation.Introspected.AccessKind.FIELD,
        includes = {"a", "b"}, excludes = {"b"})
public class Models { }''').compile()

        then:
        result.success
        propertyNames(result, 'example.Fields') == ['a'] as Set
    }

    def "a class that @GraphQLModels lists is introspected with the default access without a declared @Introspected"() {
        when:
        def result = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
                .source('example.Fields', FIELDS)
                .source('example.Models', HEADER + '@GraphQLModels(classes = Fields.class) public class Models { }').compile()

        then:
        result.success
        propertyNames(result, 'example.Fields').empty
    }

    def "classes of @GraphQLModels and packages of a declared @Introspected are merged with a warning"() {
        when:
        def result = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
                .source('example.Fields', FIELDS)
                .source('example.Models', HEADER + '''
@GraphQLModels(classes = Fields.class)
@io.micronaut.core.annotation.Introspected(packages = "example", includedAnnotations = Deprecated.class)
public class Models { }''').compile()

        then:
        result.warnings.any { it.contains('@GraphQLModels on example.Models lists classes') && it.contains('declared @Introspected') }
    }

    def "classes of @GraphQLModels and classes of a declared @Introspected are merged without a warning"() {
        when:
        def result = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
                .source('example.Fields', FIELDS)
                .source('example.Models', HEADER + '''
@GraphQLModels(classes = Fields.class)
@io.micronaut.core.annotation.Introspected(classes = String.class)
public class Models { }''').compile()

        then:
        result.warnings.every { !it.contains('@GraphQLModels on example.Models') }
    }

    def "a package repeated in @GraphQLModels and in a declared @Introspected does not crash and raises no mixed-source warning"() {
        when:
        def result = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
                .source('example.Fields', FIELDS)
                .source('example.Models', HEADER + '''
@GraphQLModels(classes = Fields.class, packages = {"example", "example"}, includedAnnotations = Deprecated.class)
@io.micronaut.core.annotation.Introspected(packages = {"example", "example"}, includedAnnotations = Deprecated.class)
public class Models { }''').compile()

        then:
        result.success
        result.warnings.every { !it.contains('declared @Introspected') }
    }

    def "a class name of a declared @Introspected counts as a class in the mixed-source warning"() {
        when:
        def result = new JavaParserCompilation().schema('schema.graphqls', SCHEMA)
                .source('example.Fields', FIELDS)
                .source('example.Models', HEADER + '''
@GraphQLModels(packages = "example", includedAnnotations = Deprecated.class)
@io.micronaut.core.annotation.Introspected(classNames = {"example.Fields", "example.Fields"})
public class Models { }''').compile()

        then:
        result.warnings.any { it.contains('@GraphQLModels on example.Models lists packages') && it.contains('declared @Introspected') }
    }

    static final String LOADER = HEADER + '''
@jakarta.inject.Singleton
public class NameLoader implements org.dataloader.BatchLoader<String, String> {
    @io.micronaut.scheduling.annotation.ExecuteOn("io")
    @Override
    public CompletionStage<List<String>> load(List<String> keys) { return java.util.concurrent.CompletableFuture.completedFuture(keys); }
}'''

    def "@ExecuteOn on the load method of a batch loader is a warning that names the method and the fix, whatever the schema directory"() {
        when:
        def result = new VisitorCompilation().withoutSchemaOption().source('example.NameLoader', LOADER).compile()

        then:
        result.success
        result.errors.empty
        result.warnings == ['[execute-on-load-method] example.NameLoader#load(java.util.List): @ExecuteOn on the load method of a batch '
                + 'loader is ignored, because the library reads the annotation from the class of the loader.\n'
                + '    at example.NameLoader#load(java.util.List)\n'
                + '    fix: put @ExecuteOn on the class example.NameLoader and remove it from the method']
    }

    def "a build that turns compiler warnings into errors fails on the @ExecuteOn of a load method"() {
        when:
        def result = new VisitorCompilation().withoutSchemaOption().compilerFlag('-Werror').source('example.NameLoader', LOADER).compile()

        then:
        !result.success
    }

    def "the warning for @ExecuteOn on a load method is off with the checks"() {
        when:
        def result = new VisitorCompilation().withoutSchemaOption().option(ProcessorOptions.CHECKS, 'false')
                .source('example.NameLoader', LOADER).compile()

        then:
        result.success
        result.warnings.empty
    }

    private static VisitorContext mockContext(List<String> reported) {
        Map<String, String> options = [(ProcessorOptions.CHECKS): 'true']
        return [
                getOptions          : { -> options },
                getProjectDir       : { -> Optional.empty() },
                getClassesOutputPath: { -> Optional.empty() },
                fail                : { Object... arguments -> reported.add('error ' + arguments[0]) },
                warn                : { Object... arguments -> reported.add('warning ' + arguments[0]) },
        ] as VisitorContext
    }

    def "a class that cannot be read for the batch loader check does not fail the build"() {
        given: 'a bean that carries @ExecuteOn, whose members cannot be read the first time'
        List<String> reported = []
        int reads = 0
        ClassElement element = [
                getName              : { -> 'example.Unreadable' },
                hasStereotype        : { Object... arguments -> arguments[0] == 'io.micronaut.scheduling.annotation.ExecuteOn' },
                hasDeclaredStereotype: { Object... arguments -> arguments[0] == 'jakarta.inject.Singleton' },
                hasDeclaredAnnotation: { Object... arguments -> false },
                isInterface          : { -> false },
                isAbstract           : { -> false },
                isEnum               : { -> false },
                isRecord             : { -> false },
                getEnclosedElements  : { Object... arguments ->
                    if (reads++ == 0) {
                        throw new IllegalStateException('the members cannot be read')
                    }
                    return []
                },
        ] as ClassElement
        VisitorContext context = mockContext(reported)
        GraphQLToolsVisitor visitor = new GraphQLToolsVisitor()

        when:
        visitor.start(context)
        visitor.visitClass(element, context)

        then:
        reads >= 1
        reported.empty
    }

    // Micronaut's control flow of the rounds: the visitor must let it through, so that the compiler postpones or reports the element
    static class ProcessingException extends RuntimeException {
        ProcessingException(String message) {
            super(message)
        }
    }

    static class PostponeToNextRoundException extends RuntimeException {
        PostponeToNextRoundException(String message) {
            super(message)
        }
    }

    def "#thrown during the batch loader check is rethrown, not swallowed"() {
        given:
        List<String> reported = []
        int reads = 0
        ClassElement element = [
                getName              : { -> 'example.Postponed' },
                hasStereotype        : { Object... arguments -> arguments[0] == 'io.micronaut.scheduling.annotation.ExecuteOn' },
                hasDeclaredStereotype: { Object... arguments -> arguments[0] == 'jakarta.inject.Singleton' },
                hasDeclaredAnnotation: { Object... arguments -> false },
                isInterface          : { -> false },
                isAbstract           : { -> false },
                isEnum               : { -> false },
                isRecord             : { -> false },
                getEnclosedElements  : { Object... arguments ->
                    // only the first read, the one of the batch loader check, fails: a later read would throw it again
                    if (reads++ == 0) {
                        throw exception.newInstance('postponed')
                    }
                    return []
                },
        ] as ClassElement
        VisitorContext context = mockContext(reported)
        GraphQLToolsVisitor visitor = new GraphQLToolsVisitor()
        visitor.start(context)

        when:
        visitor.visitClass(element, context)

        then:
        thrown(exception)
        reported.empty

        where:
        exception << [ProcessingException, PostponeToNextRoundException]
        thrown = exception.simpleName
    }

    def "a module whose only annotation of the library is @ExecuteOn gets the checks of the start of the visitor"() {
        when:
        def result = new VisitorCompilation().source('example.NameLoader', LOADER).option(ProcessorOptions.CHECKS, 'maybe').compile()

        then:
        !result.success
        result.findings == ['[processor-option-invalid] -']
    }
}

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

import io.micronaut.core.annotation.AccessorsStyle
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import org.jspecify.annotations.Nullable
import spock.lang.Specification
import spock.lang.TempDir

import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path

class ModelBeanSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''enum Color { RED, GREEN }

interface Node {
  id: ID!
  children: [Node!]!
}

union SearchResult = Product | Folder

"""
An item that is for sale.
"""
type Product implements Node {
  id: ID!
  "The display name."
  name: String!
  nickname: String
  stars: Int!
  active: Boolean!
  maybeStars: Int
  tags: [String!]!
  aliases: [String]
  color: Color!
  oldName: String @deprecated(reason: "Use name.")
  "Has an argument, so a type contract resolves it."
  reviews(first: Int): [Review!]!
  children: [Node!]!
}

type Folder implements Node {
  id: ID!
  children: [Folder!]!
}

type Review {
  body: String!
}

type Query {
  products: [Product!]!
}
'''

    def "the object types are beans that match the golden snapshot and compile with the emitted interfaces"() {
        given:
        def files = generate()

        expect:
        new GoldenFiles().assertMatches('model-bean-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "a bean is a final introspected class with a private field, a getter and a setter for each property in schema order"() {
        given:
        def product = load().loadClass('com.example.model.Product')

        expect:
        !product.isRecord()
        Modifier.isFinal(product.modifiers)
        product.isAnnotationPresent(Introspected)
        product.declaredFields*.name == ['id', 'name', 'nickname', 'stars', 'active', 'maybeStars', 'tags', 'aliases', 'color', 'oldName',
                'children']
        product.declaredFields.every { Modifier.isPrivate(it.modifiers) }
        product.declaredMethods.findAll { it.name.startsWith('get') }*.name.sort() ==
                ['getActive', 'getAliases', 'getChildren', 'getColor', 'getId', 'getMaybeStars', 'getName', 'getNickname', 'getOldName',
                 'getStars', 'getTags']
        product.declaredMethods.findAll { it.name.startsWith('set') }.size() == 11
    }

    def "a resolver field is absent from the bean"() {
        given:
        def product = load().loadClass('com.example.model.Product')

        expect:
        product.declaredFields.every { it.name != 'reviews' }
        product.declaredMethods.every { !it.name.toLowerCase().contains('reviews') }
        !generate().find { it.path() == 'com/example/model/Product.java' }.content().contains('reviews')
    }

    def "the accessors are typed like the record components and carry the nullable annotation, the deprecation and no serialization annotation"() {
        given:
        def product = load().loadClass('com.example.model.Product')
        def getters = product.declaredMethods.findAll { it.name.startsWith('get') }.collectEntries { [(it.name): it] }

        expect:
        getters.getStars.returnType == int
        getters.getActive.returnType == boolean
        getters.getMaybeStars.returnType == Integer
        getters.getName.returnType == String
        getters.getNickname.annotatedReturnType.isAnnotationPresent(Nullable)
        getters.getMaybeStars.annotatedReturnType.isAnnotationPresent(Nullable)
        !getters.getName.annotatedReturnType.isAnnotationPresent(Nullable)
        getters.getOldName.isAnnotationPresent(Deprecated)
        product.getDeclaredMethod('setOldName', String).isAnnotationPresent(Deprecated)
        product.declaredFields.find { it.name == 'nickname' }.annotatedType.isAnnotationPresent(Nullable)
        product.annotations*.annotationType()*.name.every { !it.toLowerCase().contains('serde') && !it.contains('jackson') }
    }

    def "a bean implements its interfaces and unions, and the interface accessors are getters with no accessor style"() {
        given:
        def loader = load()
        def product = loader.loadClass('com.example.model.Product')
        def node = loader.loadClass('com.example.model.Node')

        expect:
        product.interfaces*.simpleName as Set == ['Node', 'SearchResult'] as Set
        node.isSealed()
        node.permittedSubclasses*.simpleName as Set == ['Product', 'Folder'] as Set
        node.declaredMethods*.name as Set == ['getId', 'getChildren'] as Set
        !node.isAnnotationPresent(AccessorsStyle)
    }

    def "a package of beans is not null-marked, a nullable position keeps its annotation and equals takes a nullable Object"() {
        given:
        def files = generate()
        def product = files.find { it.path() == 'com/example/model/Product.java' }.content()

        expect:
        files.find { it.path() == 'com/example/model/package-info.java' }.content() == 'package com.example.model;\n'
        product.contains('import org.jspecify.annotations.Nullable;')
        product.contains('private @Nullable String nickname;')
        product.contains('public boolean equals(@Nullable Object other)')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the equals parameter of a bean carries an explicit Micronaut annotation and none when the annotation is empty"() {
        given:
        def micronaut = generate(SCHEMA, bean().nullableAnnotation('io.micronaut.core.annotation.Nullable').build())
                .find { it.path() == 'com/example/model/Product.java' }.content()
        def none = generate(SCHEMA, bean().nullableAnnotation('').build()).find { it.path() == 'com/example/model/Product.java' }.content()

        expect:
        micronaut.contains('import io.micronaut.core.annotation.Nullable;')
        micronaut.contains('public boolean equals(@Nullable Object other)')
        none.contains('public boolean equals(Object other)')
    }

    def "equals, hashCode and toString follow the properties and the setters change the state"() {
        given:
        def loader = load()
        def folder = loader.loadClass('com.example.model.Folder')
        def one = folder.getConstructor().newInstance()
        def two = folder.getConstructor().newInstance()

        when:
        one.setId('f1')
        two.setId('f1')

        then:
        one == two
        one.hashCode() == two.hashCode()
        one.toString() == 'Folder{id=f1, children=null}'
        one.getId() == 'f1'

        when:
        two.setId('f2')

        then:
        one != two
    }

    def "the output is deterministic and an input is still a record"() {
        given:
        def files = generate('input Filter { name: String }\n' + SCHEMA)

        expect:
        files == generate('input Filter { name: String }\n' + SCHEMA)
        load(files).loadClass('com.example.model.Filter').isRecord()
    }

    static final String BOOK_SCHEMA = '''type Book {
  id: ID!
  title: String!
  rating: Int
}

input BookInput {
  id: ID
  title: String!
  tags: [String!]
  note: String
}

type Query {
  book(input: BookInput): Book
}
'''

    def "beanConstructor ALL_ARGS adds a no-arg and an all-args constructor and matches the golden snapshot and compiles"() {
        given:
        def files = generate(BOOK_SCHEMA, allArgs())

        expect:
        new GoldenFiles().assertMatches('bean-constructor-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the all-args constructor takes the properties in schema order with their exact types, and the no-arg constructor stays"() {
        given:
        def book = load(generate(BOOK_SCHEMA, allArgs())).loadClass('com.example.model.Book')
        def constructor = book.getConstructor(String, String, Integer)
        def made = constructor.newInstance('b1', 'Dune', 5)
        def empty = book.getConstructor().newInstance()

        expect:
        book.constructors.size() == 2
        Modifier.isPublic(constructor.modifiers)
        constructor.parameterTypes as List == [String, String, Integer]
        constructor.parameters[2].annotatedType.isAnnotationPresent(Nullable)
        !constructor.parameters[1].annotatedType.isAnnotationPresent(Nullable)
        made.id == 'b1'
        made.title == 'Dune'
        made.rating == 5
        empty.id == null
        made != empty
        book.declaredMethods.findAll { it.name.startsWith('set') }*.name.sort() == ['setId', 'setRating', 'setTitle']
    }

    def "a primitive property is a primitive parameter, in the order of the properties, and a model without properties has no extra constructor"() {
        given:
        def files = generate('''type Stock {
  count: Int!
  active: Boolean!
  weight: Float!
  name: String!
}

type Empty {
  ping(first: Int): Int
}

type Query {
  stock: Stock
  empty: Empty
}
''', allArgs())
        def loader = load(files)
        def stock = loader.loadClass('com.example.model.Stock')
        def empty = loader.loadClass('com.example.model.Empty')

        expect:
        stock.getConstructor(int, boolean, double, String).newInstance(3, true, 1.5d, 'n').getWeight() == 1.5d
        stock.getConstructor().newInstance().getCount() == 0
        empty.constructors.size() == 1
        empty.getConstructor().newInstance() != null
    }

    def "an object type that interfaceTypes makes an interface has no constructor, and the types next to it keep theirs"() {
        given:
        def schema = '''type Product {
  id: ID!
  name: String
}

type Book {
  id: ID!
  title: String!
}

type Query {
  product: Product
  book: Book
}
'''
        def options = allArgs().toBuilder().interfaceTypes(['Product']).sealedAbstractTypes(SealedAbstractTypes.NEVER).build()
        def loader = load(generate(schema, options))
        def product = loader.loadClass('com.example.model.Product')
        def book = loader.loadClass('com.example.model.Book')

        expect:
        product.isInterface()
        product.constructors.size() == 0
        book.constructors.size() == 2
        book.getConstructor(String, String).newInstance('b1', 'Dune').title == 'Dune'
        book.getConstructor().newInstance().title == null
    }

    def "an input stays a record under beanConstructor ALL_ARGS"() {
        expect:
        load(generate(BOOK_SCHEMA, allArgs())).loadClass('com.example.model.BookInput').isRecord()
    }

    def "an explicit NONE writes the files of the default"() {
        expect:
        generate(BOOK_SCHEMA, bean().beanConstructor(BeanConstructor.NONE).build()) == generate(BOOK_SCHEMA, bean().build())
    }

    def "a bean with beanConstructor unset matches the default golden, which has no constructor of its own"() {
        expect:
        new GoldenFiles().assertMatchesOnly('bean-default-java', generate(BOOK_SCHEMA, bean().build()), 'com/example/model/Book.java')
    }

    def "ALL_ARGS changes only the model files, and a model-style RECORD with ALL_ARGS is an error"() {
        given:
        def plain = generate(BOOK_SCHEMA, bean().build())
        def with = generate(BOOK_SCHEMA, allArgs())

        expect:
        plain.findAll { !with.contains(it) }*.path() == ['com/example/model/Book.java']
        Options.builder().packageName('com.example').beanConstructor(BeanConstructor.ALL_ARGS).build().validate()*.optionName() ==
                ['beanConstructor']
    }

    private static Options.Builder bean() {
        Options.builder().packageName('com.example').modelStyle(ModelStyle.BEAN)
    }

    private static Options allArgs() {
        bean().beanConstructor(BeanConstructor.ALL_ARGS).build()
    }

    private ClassLoader load(List<GeneratedFile> files = generate()) {
        new JavaInMemoryCompiler().load(files)
    }

    private List<GeneratedFile> generate(String schema = SCHEMA, Options options = bean().build()) {
        Path file = Files.writeString(dir.resolve('schema.graphqls'), schema)
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }
}

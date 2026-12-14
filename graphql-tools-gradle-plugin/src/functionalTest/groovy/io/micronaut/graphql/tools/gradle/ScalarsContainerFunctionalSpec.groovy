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
package io.micronaut.graphql.tools.gradle

import org.gradle.testkit.runner.TaskOutcome
import spock.lang.Unroll

import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The {@code scalars { }} container of a client spec: three scalars (a class only, a class with a wire form, a class with a codec)
 * in the Kotlin DSL and in the Groovy DSL generate sources that compile, and the container keeps the up-to-date, build cache and
 * configuration cache behaviour of the flat options it stands for. A scalar name in {@code typeMappings} fails the build.
 */
class ScalarsContainerFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String SCALAR_SCHEMA = '''scalar Big
scalar Money
scalar Moment

type Query {
  invoice: Invoice
}

type Invoice {
  id: ID!
  total: Big!
  price: Money!
  issued: Moment!
}
'''

    private static final Map<String, String> SCALAR_OPERATIONS = [
            'GetInvoice.graphql': 'query GetInvoice { invoice { id total price issued } }\n']

    private static final String KTS_SCALARS = '''
            scalars {
                register("Moment") {
                    type = "java.time.Instant"
                }
                register("Big") {
                    type = "java.lang.Long"
                    wireForm = ScalarWireForm.STRING
                }
                register("Money") {
                    type = "example.Money"
                    codec = "example.MoneyCodec"
                }
            }
    '''

    private static final String GROOVY_SCALARS = '''
            scalars {
                register('Moment') {
                    type = 'java.time.Instant'
                }
                Big {
                    type = 'java.lang.Long'
                    wireForm = ScalarWireForm.STRING
                }
                register('Money') {
                    type = 'example.Money'
                    codec = 'example.MoneyCodec'
                }
            }
    '''

    private static final String MONEY = '''package example;

public record Money(long cents) {
}
'''

    private static final String MONEY_CODEC = '''package example;

import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.ScalarCodec;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Encoder;

import java.io.IOException;

public class MoneyCodec extends ScalarCodec<Money> {

    public MoneyCodec() {
        super(Money.class);
    }

    @Override
    protected void write(@NonNull Encoder encoder, @NonNull Money value) throws IOException {
        encoder.encodeLong(value.cents());
    }

    @Override
    @NonNull
    protected Money read(@NonNull Decoder decoder) throws IOException {
        return new Money(decoder.decodeLong());
    }
}
'''

    private static String spec(String scalars) {
        """
            codegen {
                mode = Mode.CLIENT
                packageName = "example.billing"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/operations")
                    }
                }
                $scalars
            }
        """
    }

    private void documents() {
        settings()
        write('src/main/graphql/schema/schema.graphqls', SCALAR_SCHEMA)
        files('src/main/graphql/operations', SCALAR_OPERATIONS)
        write('src/main/java/example/Money.java', MONEY)
        write('src/main/java/example/MoneyCodec.java', MONEY_CODEC)
    }

    private static final String DEPENDENCIES = '''
            dependencies {
                %s
                implementation("io.micronaut.serde:micronaut-serde-jackson")
            }
    '''

    private void kotlinDsl(String scalars = KTS_SCALARS) {
        documents()
        write('build.gradle.kts', """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                java
                id("io.micronaut.graphql.tools")
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri("${repository()}") } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                ${spec(scalars)}
            }
            ${String.format(DEPENDENCIES, platform('implementation'))}
        """.stripIndent())
    }

    private void groovyDsl(String scalars = GROOVY_SCALARS) {
        documents()
        write('build.gradle', """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                id 'java'
                id 'io.micronaut.graphql.tools'
            }
            repositories {
                exclusiveContent { forRepository { maven { url = uri('${repository()}') } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                mavenCentral()
            }
            graphqlTools {
                ${spec(scalars).replace('"', "'")}
            }
            dependencies {
                implementation platform('io.micronaut.platform:micronaut-platform:$PLATFORM')
                implementation 'io.micronaut.serde:micronaut-serde-jackson'
            }
        """.stripIndent())
    }

    private String model(String name) {
        project.resolve(sourcesOf('main') + '/example/billing/model/' + name + '.java').with { Files.exists(it) ? Files.readString(it) : null }
    }

    private void checkGenerated() {
        def invoice = model('GetInvoiceInvoice')
        assert invoice != null
        assert invoice.contains('Long total')
        assert invoice.contains('Money price')
        assert invoice.contains('Instant issued')
        assert exists(sourcesOf('main') + '/example/billing/model/BigWire.java')
        assert model('MoneyWire').contains('extends MoneyCodec')
    }

    @Unroll
    def "the Kotlin DSL registers three scalars, generates sources that compile, and is up to date on Gradle #gradle"() {
        given:
        kotlinDsl()

        when:
        def first = build(gradle, 'compileJava')

        then:
        outcome(first, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(first, ':compileJava') == TaskOutcome.SUCCESS
        checkGenerated()

        when:
        def again = build(gradle, 'compileJava')

        then:
        outcome(again, ':compileJava') == TaskOutcome.UP_TO_DATE

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the Groovy DSL registers three scalars, with the shorthand too, generates sources that compile, and is up to date on Gradle #gradle"() {
        given:
        groovyDsl()

        when:
        def first = build(gradle, 'compileJava')

        then:
        outcome(first, ':compileJava') == TaskOutcome.SUCCESS
        checkGenerated()

        when:
        def again = build(gradle, 'compileJava')

        then:
        outcome(again, ':compileJava') == TaskOutcome.UP_TO_DATE

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a scalar setting is an input: a different wire form reruns the generation, and a clean build is restored from the build cache on Gradle #gradle"() {
        given:
        kotlinDsl()
        build(gradle, 'generateGraphQL')

        when:
        kotlinDsl(KTS_SCALARS.replace('ScalarWireForm.STRING', 'ScalarWireForm.NUMBER'))
        def changed = build(gradle, 'generateGraphQL')

        then:
        outcome(changed, ':generateGraphQL') == TaskOutcome.SUCCESS

        when:
        build(gradle, 'clean')
        def restored = build(gradle, 'generateGraphQL')

        then:
        outcome(restored, ':generateGraphQL') == TaskOutcome.FROM_CACHE

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the configuration cache stores and reuses a build with a scalars block in the #dsl DSL on Gradle #gradle"() {
        given:
        dsl == 'Kotlin' ? kotlinDsl() : groovyDsl()

        when:
        def first = build(gradle, CONFIGURATION_CACHE, 'compileJava')
        def second = build(gradle, CONFIGURATION_CACHE, 'compileJava')

        then:
        !cacheProblems(first)
        first.output.contains('Configuration cache entry stored')
        second.output.contains('Reusing configuration cache')
        outcome(second, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(second, ':compileJava') == TaskOutcome.UP_TO_DATE

        where:
        [dsl, gradle] << [['Kotlin', 'Groovy'], GRADLE_VERSIONS].combinations()
    }

    @Unroll
    def "the container form generates the same sources as a task whose options are set as the flat generator keys on Gradle #gradle"() {
        given:
        documents()
        write('build.gradle.kts', kotlinBuild("""
            codegen("container") {
                mode = Mode.CLIENT
                packageName = "example.billing"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/operations")
                    }
                }
                publishTypeMappings = false
                $KTS_SCALARS
            }
            codegen("flat") {
                mode = Mode.CLIENT
                packageName = "example.billing"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/operations")
                    }
                }
                publishTypeMappings = false
            }
        """) + '''
            tasks.named<io.micronaut.graphql.tools.gradle.GenerateGraphQLTask>("generateFlatGraphQL") {
                options.put("typeMappings.Moment", "java.time.Instant")
                options.put("typeMappings.Big", "java.lang.Long")
                options.put("scalarWireForms.Big", "STRING")
                options.put("typeMappings.Money", "example.Money")
                options.put("scalarCodecs.Money", "example.MoneyCodec")
            }
        ''')

        when:
        def result = build(gradle, 'generateContainerGraphQL', 'generateFlatGraphQL')
        def container = snapshot(sourcesOf('container'))

        then:
        outcome(result, ':generateContainerGraphQL') == TaskOutcome.SUCCESS
        outcome(result, ':generateFlatGraphQL') == TaskOutcome.SUCCESS
        !container.isEmpty()
        container == snapshot(sourcesOf('flat'))

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a scalar that has only a wire form takes its class from a dependency's mappings file on Gradle #gradle"() {
        given:
        documents()
        def jar = project.resolve('libs/types.jar')
        Files.createDirectories(jar.parent)
        new ZipOutputStream(Files.newOutputStream(jar)).withCloseable { zip ->
            zip.putNextEntry(new ZipEntry('META-INF/micronaut-graphql-tools/type-mappings.properties'))
            zip.write('Big=java.lang.Long\nMoney=example.Money\nMoment=java.time.Instant\n'.getBytes('UTF-8'))
            zip.closeEntry()
        }
        write('build.gradle.kts', kotlinBuild(spec('''
                scalars {
                    register("Big") {
                        wireForm = ScalarWireForm.STRING
                    }
                }
        ''')) + '\ndependencies { implementation(files("libs/types.jar")) }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        model('GetInvoiceInvoice').contains('Long total')
        exists(sourcesOf('main') + '/example/billing/model/BigWire.java')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "typeMappings still maps the class of an object type on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappings.put("Book", "example.Book") }'))

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a description that mentions a scalar does not make an object type one on Gradle #gradle"() {
        given:
        settings()
        schema('''type Query {
  money: Money
}

"""
The old model.
scalar Money
"""
type Money {
  cents: Int!
}
''')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappings.put("Money", "example.Money") }'))

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "moving a scalar from scalars to typeMappings is not served from the up-to-date check or the build cache on Gradle #gradle"() {
        given:
        kotlinDsl()
        build(gradle, 'generateGraphQL')

        when:
        kotlinDsl(KTS_SCALARS.replace('type = "java.lang.Long"', '').replace('wireForm = ScalarWireForm.STRING', 'wireForm = ScalarWireForm.STRING') +
                '\ntypeMappings.put("Big", "java.lang.Long")\n')
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.output.contains("typeMappings has the key 'Big'")

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a scalar name in typeMappings fails with a message that names scalars and the key, and a field coordinate still works on Gradle #gradle"() {
        given:
        kotlinDsl('typeMappings.put("Big", "java.lang.Long")')

        when:
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.output.contains("typeMappings has the key 'Big'")
        failed.output.contains('scalars { register("Big")')

        when:
        kotlinDsl(KTS_SCALARS + '\ntypeMappings.put("Invoice.total", "java.lang.Long")\n')
        def result = build(gradle, 'generateGraphQL')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS

        where:
        gradle << GRADLE_VERSIONS
    }
}

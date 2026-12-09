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
package example.scalars

import io.micronaut.context.ApplicationContext

// The Groovy suite runs on the JVM: the standard scalars of the scalars module, from the schema to the JSON of the response.
class ScalarsSpec extends ScalarHandlingSpec {

    void 'an unknown scalar id fails the startup'() {
        when:
        ApplicationContext.run(['micronaut.graphql.tools.scalars.local-dat.enabled': false], ScalarsFixtures.DEFAULTS).close()

        then:
        def failure = thrown(Exception)
        def messages = generateMessages(failure)
        messages.contains('micronaut.graphql.tools.scalars.local-dat')
        messages.contains('local-date')
    }

    void 'a misspelled property of a known scalar fails the startup'() {
        when:
        ApplicationContext.run(['micronaut.graphql.tools.scalars.local-date.nmae': 'Date'], ScalarsFixtures.DEFAULTS).close()

        then:
        def failure = thrown(Exception)
        def messages = generateMessages(failure)
        messages.contains('micronaut.graphql.tools.scalars.local-date.nmae')
        messages.contains('enabled, name, format')
    }

    private static String generateMessages(Throwable failure) {
        StringBuilder messages = new StringBuilder()
        for (Throwable t = failure; t != null; t = t.cause) {
            messages.append(t.message).append('\n')
        }
        messages.toString()
    }

    void 'an invalid value is an error that names the scalar'() {
        given:
        ApplicationContext context = ApplicationContext.run([:], ScalarsFixtures.DEFAULTS)

        when:
        def literal = execute(context, '{ bookedOn(date: "next week") }')
        def variable = execute(context, 'query ($d: Duration!) { elapsed(spent: $d) }', [d: '90 minutes'])

        then:
        literal.errors.size() == 1
        literal.errors[0].message.contains('LocalDate')
        variable.errors.size() == 1
        variable.errors[0].message.contains('Duration')

        cleanup:
        context?.close()
    }

    void 'a JSON number that cannot be written is an error that names the scalar'() {
        given:
        ApplicationContext context = ApplicationContext.run([:], ScalarsFixtures.DEFAULTS)

        when:
        def result = execute(context, 'query ($j: JSON) { payload(data: $j) }', [j: value])
        def literal = execute(context, '{ payload(data: {a: 1e10000}) }')

        then:
        result.errors.size() == 1
        result.errors[0].message.contains('JSON')
        literal.errors.size() == 1
        literal.errors[0].message.contains('JSON')

        cleanup:
        context?.close()

        where:
        value << [[a: Double.NaN], [a: [new BigDecimal('1e-10000')]], [new BigDecimal('1e10000')]]
    }

}

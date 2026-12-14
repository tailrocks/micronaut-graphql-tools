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
package example.library

import io.micronaut.core.beans.BeanIntrospector
import spock.lang.Specification

// What micronaut-inject-groovy builds for a Groovy record. Under Micronaut 4 and Groovy 4 the introspection had no constructor arguments
// and read each component through a getX() method that the record does not have, which is why the generator does not write Groovy
// records (codegen.adoc). Micronaut 5 and Groovy 5 build and read it correctly: the default model form stays a class with properties
// until the maintainers decide otherwise.
class GroovyRecordIntrospectionSpec extends Specification {

    def 'Micronaut writes an introspection for a Groovy record with its constructor arguments'() {
        given:
        def introspection = BeanIntrospector.SHARED.getIntrospection(Snapshot)

        expect:
        introspection.beanProperties*.name as Set == ['id', 'title'] as Set
        introspection.constructorArguments*.name == ['id', 'title']
    }

    def 'the introspection of a Groovy record reads a component through the accessor of the record'() {
        given:
        def introspection = BeanIntrospector.SHARED.getIntrospection(Snapshot)
        def record = new Snapshot('s1', 'Engines')

        expect:
        record.id() == 's1'
        !Snapshot.methods.any { it.name == 'getId' }
        introspection.getRequiredProperty('id', String).get(record) == 's1'
        introspection.instantiate('s2', 'Fuel').title() == 'Fuel'
    }
}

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
package example.accessorcase

import example.accessorcase.model.Guarded
import example.accessorcase.model.Named
import example.accessorcase.model.Open
import spock.lang.Specification

// An interface field named aB: the interface declares getAB, which Groovy would not write for a property aB (it writes getaB), so the classes that
// implement it compile, with a guard on the field or without, and the value reads through the interface.
class AccessorCaseSpec extends Specification {

    def "the #type of an interface with the fields aB and xAxis reads them through the interface"() {
        given:
        Named named = type.constructors.find { it.parameterCount == 3 }.newInstance(1, 2, 3)

        expect:
        named.getAB() == 1
        named.getXAxis() == 2

        where:
        type << [Open, Guarded]
    }
}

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
package example.guards

import example.guards.model.Both
import example.guards.model.Deep
import example.guards.model.Direct
import example.guards.model.Impl
import example.guards.model.Member
import example.guards.model.ProbeInput
import example.guards.model.Plain
import example.guards.model.Twice
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.graphql.tools.internal.model.ModelMemberIndex
import io.micronaut.security.annotation.Secured
import spock.lang.Specification
import spock.lang.Unroll

class InterfaceGuardsSpec extends Specification {

    @Unroll
    def 'the property bound to #field of #type carries the guards #expected'() {
        when:
        def properties = new ModelMemberIndex(BeanIntrospection.getIntrospection(type)).properties(field)

        then:
        properties.size() == 1
        properties[0].annotationMetadata.stringValues(Secured) as List == expected

        where:
        type   | field    | expected
        Impl   | 'token'  | ['ADMIN']
        Impl   | 'Shout'  | ['ADMIN']
        Direct | 'token'  | ['ADMIN']
        Direct | 'xAxis'  | ['ADMIN']
        Direct | 'Upper'  | ['ADMIN']
        Direct | 'URL'    | ['ADMIN']
        Direct | 'X'      | ['ADMIN']
        Direct | 'isFoo'  | ['ADMIN']
        Direct | 'aB'     | ['ADMIN']
        Direct | 'a'      | ['ADMIN']
        Direct | 'aBc'    | ['ADMIN']
        Direct | 'Abc'    | ['ADMIN']
        Direct | 'xURL'   | ['ADMIN']
        Direct | 'a1'     | ['ADMIN']
        Plain  | 'token'  | []
        Both   | 'token'  | ['ADMIN']
        Both   | 'Shout'  | ['ADMIN']
        Both   | 'owner'  | ['STAFF']
        Twice  | 'token'  | ['ADMIN']
        Twice  | 'Shout'  | ['ADMIN']
        Deep   | 'secret' | ['ADMIN']
        Member | 'secret' | ['ADMIN']
        ProbeInput | 'secret' | ['ADMIN']
        ProbeInput | 'open' | []
    }

    @Unroll
    def 'no property of #type is left without a guard'() {
        expect:
        BeanIntrospection.getIntrospection(type).beanProperties.every {
            it.annotationMetadata.stringValues(Secured).length > 0
        }

        where:
        type << [Direct]
    }
}

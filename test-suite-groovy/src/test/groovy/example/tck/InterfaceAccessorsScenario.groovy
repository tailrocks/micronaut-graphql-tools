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
package example.tck

import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.AccessorsStyle
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

// what the generator writes with interfaceAccessors FLUENT, whatever the model style is: a Groovy record implements it
@CompileStatic
@Introspected
@AccessorsStyle(readPrefixes = '')
interface AccessorCountry {
    String id()

    String name()

    String alpha2()

    boolean active()

    @Nullable String nickname()
}

@CompileStatic
record AccessorCountryRecord(String id, String name, String alpha2, boolean active, @Nullable String nickname) implements AccessorCountry {
}

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'interface-accessors')
class AccessorCountryQueries {

    List<AccessorCountry> accessorCountries() {
        return [
                new AccessorCountryRecord('1', 'Spain', 'ES', true, 'Iberia'),
                new AccessorCountryRecord('2', 'Peru', 'PE', false, null),
        ] as List<AccessorCountry>
    }
}

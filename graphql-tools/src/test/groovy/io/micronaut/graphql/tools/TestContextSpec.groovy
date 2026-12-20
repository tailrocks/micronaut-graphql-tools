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
package io.micronaut.graphql.tools

import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsKeepAlive
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsKeepAlive

class TestContextSpec extends AbstractSpec {

    void "a test context has no websocket keep-alive that could stop it"() {
        when:
        startContext(null)

        then:
        !applicationContext.containsBean(GraphQLApolloWsKeepAlive)
        !applicationContext.containsBean(LibraryGraphQLApolloWsKeepAlive)
    }

}

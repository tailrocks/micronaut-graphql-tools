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
package example.client

import example.client.ServiceClient.Viewer
import groovy.transform.CompileStatic
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

/**
 * Operations with a deadline: a call that takes longer than its {@code timeout} fails as a timeout, whatever the read timeout of the
 * transport is.
 */
@CompileStatic
@GraphQLClient(value = '/', endpoint = '/slow/graphql', schema = 'server')
interface TimeoutClient {

    // tag::operations[]
    @GraphQLOperation(value = 'query Viewer { currentUser { username } }', timeout = '1s')
    @Nullable
    Viewer quick()

    @GraphQLOperation(value = 'query Viewer { currentUser { username } }', timeout = '${example.client.viewer-timeout:30s}')
    @Nullable
    Viewer configurable()

    @GraphQLOperation('query Viewer { currentUser { username } }')
    @Nullable
    Viewer unbounded()
    // end::operations[]

}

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

import groovy.transform.Canonical
import groovy.transform.CompileStatic
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation
import io.micronaut.serde.annotation.Serdeable

/**
 * The operations of the conditions of the client corpus: merged occurrences of a field under @include, and literal @skip and
 * @include directives. The processor checks the result of each method against its selection set and compiles it.
 */
@CompileStatic
@GraphQLClient(value = '/', schema = 'server')
interface MergedConditionsClient {

    /** A field that one occurrence selects only when a variable holds: a nullable target. */
    @Serdeable
    @Canonical
    static class MergedBook {
        String title
        @Nullable Integer year
    }

    @Serdeable
    @Canonical
    static class YearBook {
        int year
    }

    @Serdeable
    @Canonical
    static class IdYear {
        String id
        int year
    }

    @Serdeable
    @Canonical
    static class IdOnly {
        String id
    }

    @GraphQLOperation('mergedConditions')
    List<MergedBook> merged(boolean showYear)

    @GraphQLOperation('sharedConditions')
    List<YearBook> shared(boolean showYear)

    @GraphQLOperation('conditionalParent')
    @Nullable List<YearBook> conditionalParent(boolean showBooks)

    @GraphQLOperation('includeTrue')
    String includeTrue()

    @GraphQLOperation('skipFalse')
    String skipFalse()

    @GraphQLOperation('inlineIncludeTrue')
    List<IdYear> inlineIncludeTrue()

    @GraphQLOperation('spreadSkipFalse')
    List<IdYear> spreadSkipFalse()

    @GraphQLOperation('fieldNever')
    List<IdOnly> fieldNever()

    @GraphQLOperation('inlineNever')
    List<IdOnly> inlineNever()

    @GraphQLOperation('spreadNever')
    List<IdOnly> spreadNever()
}

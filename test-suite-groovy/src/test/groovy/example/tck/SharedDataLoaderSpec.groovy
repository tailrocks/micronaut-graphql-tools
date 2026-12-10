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

import io.micronaut.graphql.tools.tck.SharedDataLoaderTck
import spock.lang.Specification

/**
 * The checks of the cache that executions share for a batch loader that prove the loader bean and the DataLoader parameter bind
 * from Groovy (JVM only): a second request is answered from the cache and two concurrent executions share one batch call. The
 * Java suite runs all the checks.
 */
class SharedDataLoaderSpec extends Specification {

    def "check #check"() {
        expect: 'the failure message names the expectation that did not hold'
        SharedDataLoaderTck.run(check)

        where:
        check << SharedDataLoaderTck.bindingChecks()
    }
}

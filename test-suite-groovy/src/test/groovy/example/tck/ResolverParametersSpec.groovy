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

import io.micronaut.graphql.tools.tck.ResolverParametersTck
import spock.lang.Specification

class ResolverParametersSpec extends Specification {

    void 'the resolver changes the supplied response object'() {
        when:
        ResolverParametersTck.suppliedResponse()

        then:
        noExceptionThrown()
    }

    void 'request and principal are absent on a direct call'() {
        when:
        ResolverParametersTck.absentRequest()

        then:
        noExceptionThrown()
    }

    void 'a context value read by its type fails its field when none or several match'() {
        when:
        ResolverParametersTck.contextValueByTypeFailures()

        then:
        noExceptionThrown()
    }

    void 'an unavailable response fails only its own field on a direct call'() {
        when:
        ResolverParametersTck.absentResponse()

        then:
        noExceptionThrown()
    }

}

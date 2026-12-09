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
package example.tester

import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledInNativeImage

// The tester is test-time code, so this test runs on the JVM only.
@DisabledInNativeImage
@MicronautTest(environments = [TESTER])
class TesterTest : TesterHandlingSpec() {

    @Test
    fun `a null field is null in the data`() {
        tester.execute("{ testerBook(id: \"none\") { id } }").assertNoErrors().assertPathNull("testerBook")
    }

    @Test
    fun `a variable that does not bind is an error of the response`() {
        val response = tester.request("query(\$count: Int!) { testerPages(count: \$count) }")
            .variable("count", "many")
            .execute()

        response.assertErrorCount(1).assertErrorMessage("count")
        assertNull(response.data)
    }

    @Test
    fun `a missing variable and an unknown field are errors`() {
        tester.execute("query(\$count: Int!) { testerPages(count: \$count) }").assertErrorCount(1).assertErrorMessage("count")
        tester.execute("{ nothing }").assertErrorCount(1).assertErrorMessage("nothing")
    }

    @Test
    fun `a missing context value is an error of the field`() {
        tester.execute("{ testerWhoAmI }").assertErrorCount(1).assertErrorPath("testerWhoAmI")
    }

    @Test
    fun `an assertion that does not hold is an assertion error`() {
        val response = tester.execute("{ testerPages(count: 1) }")

        assertThrows(AssertionError::class.java) { response.assertPath("testerPages", 3) }
        assertThrows(AssertionError::class.java) { response.assertErrorCount(1) }
    }
}

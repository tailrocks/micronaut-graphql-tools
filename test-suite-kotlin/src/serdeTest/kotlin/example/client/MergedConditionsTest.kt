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

import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@MicronautTest
class MergedConditionsTest(private val client: MergedConditionsClient) {

    @Test
    fun aMergedFieldIsFilledOnlyWhenItsOccurrenceIsIncluded() = runBlocking {
        val withYear = client.merged(true)
        assertEquals("The Fractured Sage", withYear[0].title)
        assertEquals(1982, withYear[0].year)

        val withoutYear = client.merged(false)
        assertEquals("The Fractured Sage", withoutYear[0].title)
        assertNull(withoutYear[0].year)
    }

    @Test
    fun aSharedFieldAndAConditionalParentFollowTheirConditions() = runBlocking {
        assertEquals(1982, client.shared(true)[0].year)
        assertEquals(1982, client.conditionalParent(true)!![0].year)
    }

    @Test
    fun aLiteralIncludeTrueAndSkipFalseKeepTheField() = runBlocking {
        assertEquals("introduced introduced", client.includeTrue())
        assertEquals("introduced introduced", client.skipFalse())
    }

    @Test
    fun aLiteralInlineOrSpreadThatHoldsKeepsItsFields() = runBlocking {
        val inline = client.inlineIncludeTrue()[0]
        assertEquals("ab", inline.id)
        assertEquals(1982, inline.year)

        val spread = client.spreadSkipFalse()[0]
        assertEquals("ab", spread.id)
        assertEquals(1982, spread.year)
    }

    @Test
    fun aLiteralThatNeverHoldsLeavesItsFieldsOut() = runBlocking {
        assertEquals("ab", client.fieldNever()[0].id)
        assertEquals("ab", client.inlineNever()[0].id)
        assertEquals("ab", client.spreadNever()[0].id)
    }

}

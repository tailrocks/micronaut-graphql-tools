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
package example.client;

import example.client.MergedConditionsClient.IdOnly;
import example.client.MergedConditionsClient.IdYear;
import example.client.MergedConditionsClient.MergedBook;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@MicronautTest
class MergedConditionsTest {

    @Inject
    MergedConditionsClient client;

    @Test
    void aMergedFieldIsFilledOnlyWhenItsOccurrenceIsIncluded() {
        List<MergedBook> withYear = client.merged(true);
        assertEquals("The Fractured Sage", withYear.get(0).title());
        assertEquals(1982, withYear.get(0).year());

        List<MergedBook> withoutYear = client.merged(false);
        assertEquals("The Fractured Sage", withoutYear.get(0).title());
        assertNull(withoutYear.get(0).year());
    }

    @Test
    void aSharedFieldAndAConditionalParentFollowTheirConditions() {
        assertEquals(1982, client.shared(true).get(0).year());
        assertEquals(1982, client.conditionalParent(true).get(0).year());
    }

    @Test
    void aLiteralIncludeTrueAndSkipFalseKeepTheField() {
        assertEquals("introduced introduced", client.includeTrue());
        assertEquals("introduced introduced", client.skipFalse());
    }

    @Test
    void aLiteralInlineOrSpreadThatHoldsKeepsItsFields() {
        IdYear inline = client.inlineIncludeTrue().get(0);
        assertEquals("ab", inline.id());
        assertEquals(1982, inline.year());

        IdYear spread = client.spreadSkipFalse().get(0);
        assertEquals("ab", spread.id());
        assertEquals(1982, spread.year());
    }

    @Test
    void aLiteralThatNeverHoldsLeavesItsFieldsOut() {
        assertEquals("ab", client.fieldNever().get(0).id());
        assertEquals("ab", client.inlineNever().get(0).id());
        assertEquals("ab", client.spreadNever().get(0).id());
    }

}

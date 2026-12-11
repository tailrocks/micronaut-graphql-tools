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
package example.typefield;

import static org.junit.jupiter.api.Assertions.assertEquals;

import example.typefield.names.FilmNames;
import example.typefield.names.PetNames;
import org.junit.jupiter.api.Test;

// Two types with a field named `type` generate with nameConstants = FIELDS: one names class per type, each with its own constants (#1282).
class TypeFieldNamesTest {

    @Test
    void eachTypeHasItsOwnTypeFieldConstant() {
        assertEquals("type", PetNames.TYPE_FIELD);
        assertEquals("type", FilmNames.TYPE_FIELD);
        assertEquals("Pet", PetNames.TYPE);
        assertEquals("Film", FilmNames.TYPE);
    }
}

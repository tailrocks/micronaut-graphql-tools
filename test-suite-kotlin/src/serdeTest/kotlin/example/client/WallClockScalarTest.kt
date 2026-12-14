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

import example.wallclock.WallClockReading
import io.micronaut.serde.ObjectMapper
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

@MicronautTest
class WallClockScalarTest {

    @Inject
    lateinit var mapper: ObjectMapper

    @Test
    fun aCodecOfTheBuildKeepsTheWallClockOfAnOffsetDateTime() {
        // tag::wall-clock[]
        val expected = LocalDateTime.parse("2020-01-02T03:04:05")

        for (text in listOf("2020-01-02T03:04:05+02:00", "2020-01-02T03:04:05Z", "2020-01-02T03:04:05-05:00", "2020-01-02T03:04:05")) {
            val reading = checkNotNull(mapper.readValue("""{"moment":"$text"}""", WallClockReading::class.java))

            assertEquals(expected, reading.moment())
        }
        assertEquals("""{"moment":"2020-01-02T03:04:05"}""", mapper.writeValueAsString(WallClockReading(expected)))
        // end::wall-clock[]
    }
}

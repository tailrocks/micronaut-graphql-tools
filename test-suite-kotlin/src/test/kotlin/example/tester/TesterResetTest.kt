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

import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderCache
import io.micronaut.graphql.tools.testing.GraphQLTester
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledInNativeImage

// tag::reset[]
@DisabledInNativeImage
@MicronautTest(environments = [TESTER])
class TesterResetTest {

    @Inject
    lateinit var tester: GraphQLTester

    @Inject
    lateinit var sharedCache: GraphQLSharedLoaderCache

    @BeforeEach
    fun resetSharedCaches() {
        sharedCache.invalidateAll()
    }

    @Test
    fun `a query returns its data after the reset`() {
        tester.execute("{ testerBook(id: \"b1\") { id title } }")
            .assertNoErrors()
            .assertPath("testerBook.title", "Book b1")
    }
}
// end::reset[]

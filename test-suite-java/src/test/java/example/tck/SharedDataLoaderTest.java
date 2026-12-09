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
package example.tck;

import io.micronaut.graphql.tools.tck.SharedDataLoaderTck;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

/**
 * The checks of the cache that executions share for a batch loader, in the Java suite: hit, eviction, failure, joining a load of
 * another execution and cancelling the execution that loads. The Kotlin and Groovy suites run the two checks that prove the
 * loader beans bind from their language.
 */
class SharedDataLoaderTest {

    @TestFactory
    Stream<DynamicTest> checks() {
        return SharedDataLoaderTck.checks().stream().map(check -> DynamicTest.dynamicTest(check, () -> SharedDataLoaderTck.run(check)));
    }

}

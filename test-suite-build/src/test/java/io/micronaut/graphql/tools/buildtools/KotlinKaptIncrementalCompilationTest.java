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
package io.micronaut.graphql.tools.buildtools;

import java.util.List;
import java.util.Optional;
import java.util.Set;

class KotlinKaptIncrementalCompilationTest extends KotlinIncrementalCompilation {

    @Override
    String sample() {
        return "kotlin-kapt";
    }

    @Override
    String processorDependency() {
        return "kapt(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor\")";
    }

    @Override
    List<String> outputs() {
        return List.of("build/classes", "build/tmp/kapt3/classes");
    }

    @Override
    boolean zeroVisitsOnBodyEdit() {
        return true;
    }

    // the edited class and the module file of the compiler; the interface, new class and deleted class edits rewrite the
    // module in Gradle by default, with or without the processor, so they only have to equal the control build
    @Override
    Optional<Set<String>> pinnedBodyEditRewrites() {
        return Optional.of(Set.of(
                "build/classes/kotlin/main/example/Filler3.class",
                "build/classes/kotlin/main/META-INF/kotlin-kapt.kotlin_module"));
    }
}

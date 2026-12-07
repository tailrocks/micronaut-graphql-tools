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
package io.micronaut.graphql.tools.corpus

import groovy.transform.CompileStatic

/**
 * How the binding corpus is dealt to JVMs. A case compiles and starts in process, and the compilers keep their state in system
 * properties and thread locals, so the cases of one JVM run one after the other; Gradle runs the test classes of a task in parallel
 * forks. The corpus specs are therefore {@link #COUNT} classes each (the spec and its numbered subclasses) that deal the units to
 * themselves in turn, with the same test names whichever class runs a case. The forks of the task are set to the same number in
 * build.gradle.kts.
 */
@CompileStatic
final class CorpusShards {

    /** the number of classes a corpus spec is split into, which is the number of cases that run at the same time */
    static final int COUNT = 4

    private CorpusShards() {
    }

}

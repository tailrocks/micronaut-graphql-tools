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
 * What one binder says about one case in one language: bound, or the sorted findings. {@link #unavailable()} is what a
 * backend that does not exist yet says.
 */
@CompileStatic
final class Verdict {

    final boolean available
    final List<Finding> findings
    /** the binding manifest of a bound startup (without its `#` header lines, which name the versions), or {@code null} */
    final String manifest
    /** the normalized introspection of a bound startup that was asked for it (the drift mutation runner), or {@code null} */
    final String responses
    /** the specification result of an execution query, or {@code null} */
    final Map<String, Object> executionResult
    /** the message of a startup binding failure, or {@code null} */
    final String startupMessage
    /** where the startup failure happened: {@code context.start} or {@code lookup} (see {@link CorpusStartup}), or {@code null} */
    final String startupPhase

    private Verdict(boolean available, List<Finding> findings, String manifest, String responses = null,
                    Map<String, Object> executionResult = null, String startupMessage = null, String startupPhase = null) {
        this.available = available
        this.findings = Collections.unmodifiableList(new ArrayList<>(findings.sort(false)))
        this.manifest = manifest
        this.responses = responses
        this.executionResult = executionResult == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(executionResult))
        this.startupMessage = startupMessage
        this.startupPhase = startupPhase
    }

    static Verdict bound(String manifest = null, String responses = null, Map<String, Object> executionResult = null,
                         String startupMessage = null) {
        return new Verdict(true, [], manifest, responses, executionResult, startupMessage)
    }

    static Verdict failed(List<Finding> findings, String startupMessage = null, String startupPhase = null) {
        if (findings.empty) {
            throw new IllegalArgumentException('A failed verdict needs at least one finding')
        }
        return new Verdict(true, findings, null, null, null, startupMessage, startupPhase)
    }

    static Verdict unavailable() {
        return new Verdict(false, [], null, null, null, null)
    }

    /** @return whether nothing failed: no finding, or only warnings and notes (a compile-time verdict that lets the build pass) */
    boolean isBound() {
        return available && findings.every { !it.error }
    }

    /** @return the findings that are errors */
    List<Finding> getErrors() {
        return findings.findAll { it.error }
    }

    /** @return the lines of an expected file: {@code ok} for a bound verdict */
    List<String> lines() {
        return findings.empty ? ['ok'] : findings*.line()
    }

    /** @return code and coordinate of every finding, warnings and notes included */
    Set<String> keys() {
        return findings*.key() as Set<String>
    }

    /** @return code and coordinate of the findings that are errors */
    Set<String> errorKeys() {
        return errors*.key() as Set<String>
    }

    @Override
    String toString() {
        return available ? lines().join('\n') : 'unavailable'
    }

}

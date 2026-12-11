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

import java.nio.file.Files
import java.nio.file.Path

/** Runs startup and post-compile binding for each case, returning the startup verdict to the corpus assertions. */
@CompileStatic
final class PostCompileParityBinder implements Binder {

    private final RuntimeBinder runtimeBinder
    private final PostCompileBinder postCompileBinder = new PostCompileBinder()

    PostCompileParityBinder() {
        this(null)
    }

    /**
     * @param startups where the startup of a case is shared with the other pass that starts the same case with the same inputs (the
     *                 {@code [kotlin]} pass of the Kotlin corpus), or {@code null} to start it every time
     */
    PostCompileParityBinder(StartupCache startups) {
        this.runtimeBinder = startups == null ? new RuntimeBinder() : new RuntimeBinder(startups)
    }

    @Override
    String getName() {
        return 'post-compile verification'
    }

    @Override
    Verdict bind(BindRequest request) {
        Map<String, Object> startup = runtimeBinder.start(request)
        PostCompileOutcome postCompile = postCompileBinder.bind(request)
        Path manifest = request.work.resolve('postcompile/binding.manifest')
        require(postCompile.bound ? Files.isRegularFile(manifest) : !Files.exists(manifest), request,
                postCompile.bound ? 'post-compile verification did not persist its manifest'
                        : 'a skipped or failed post-compile bind left a manifest')
        if (postCompile.skipped) {
            require(!startup.containsKey('message') && !startup.containsKey('manifest'), request,
                    'post-compile verification skipped although startup bound or rejected the schema')
            return Verdict.bound((String) startup.get('manifest'), (String) startup.get('responses'),
                    (Map<String, Object>) startup.get('execution'), (String) startup.get('message'))
        }
        String startupMessage = (String) startup.get('message')
        String responses = (String) startup.get('responses')
        Map<String, Object> executionResult = (Map<String, Object>) startup.get('execution')
        if (startupMessage != null) {
            require(!postCompile.bound, request, 'post-compile verification bound a schema that startup rejected')
            String difference = "post-compile failure differs from startup:\n  startup: ${startupMessage}\n" +
                    "  post-compile: ${postCompile.message}"
            require(postCompile.message == startupMessage, request, difference.toString())
            require(postCompile.manifest == null, request, 'a failed post-compile bind produced a manifest')
        } else {
            require(postCompile.bound, request, "post-compile verification failed: ${postCompile.message}".toString())
            require(postCompile.message == null, request, 'a successful post-compile bind returned a failure message')
            if (startup.containsKey('manifest')) {
                require(postCompile.manifest == startup.get('manifest'), request,
                        'the post-compile manifest differs from startup')
            }
        }

        List<List<String>> lines = (List<List<String>>) startup.get('findings')
        List<Finding> findings = lines.collect { List<String> line -> new Finding(line[0], line[1], line[2]) }
        return findings.empty
                ? Verdict.bound((String) startup.get('manifest'), responses, executionResult, startupMessage)
                : Verdict.failed(findings, startupMessage, (String) startup.get('phase'))
    }

    private static void require(boolean condition, BindRequest request, String message) {
        if (!condition) {
            throw new AssertionError("${request.corpusCase.name} [${request.language.dir}]: ${message}".toString())
        }
    }
}

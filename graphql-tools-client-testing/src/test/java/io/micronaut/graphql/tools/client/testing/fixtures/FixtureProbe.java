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
package io.micronaut.graphql.tools.client.testing.fixtures;

import io.micronaut.graphql.tools.client.testing.GraphQLStubServer;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.EngineFilter;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Runs one fixture class through the JUnit launcher and reports what happened, so that a Spock spec can assert on it. */
public final class FixtureProbe {

    private FixtureProbe() {
    }

    /**
     * Runs a fixture of this package on the Jupiter engine.
     *
     * @param fixture    the simple class name
     * @param parameters JUnit configuration parameters
     * @return {@code succeeded}, {@code failures} (the messages), {@code servers} (the servers that the fixture saw) and
     *         {@code extension} (the one that the fixture registered through {@code track}, or {@code null})
     * @throws ClassNotFoundException when there is no such fixture
     */
    public static Map<String, Object> run(String fixture, Map<String, String> parameters) throws ClassNotFoundException {
        Class<?> type = Class.forName(FixtureProbe.class.getPackageName() + "." + fixture);
        FixtureSupport.SERVERS.remove(type.getName());
        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClass(type))
                .filters(EngineFilter.includeEngines("junit-jupiter"));
        parameters.forEach(request::configurationParameter);
        SummaryGeneratingListener listener = new SummaryGeneratingListener();
        LauncherFactory.create().execute(request.build(), listener);
        TestExecutionSummary summary = listener.getSummary();
        List<String> failures = summary.getFailures().stream().map(failure -> failure.getException().toString()).toList();
        List<GraphQLStubServer> servers = FixtureSupport.SERVERS.getOrDefault(type.getName(), List.of());
        Map<String, Object> result = new HashMap<>();
        result.put("succeeded", summary.getTestsSucceededCount());
        result.put("failures", failures);
        result.put("servers", servers);
        result.put("extension", FixtureSupport.EXTENSIONS.get(type.getName()));
        return result;
    }
}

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
package io.micronaut.graphql.tools.internal.protection;

import graphql.analysis.FieldComplexityCalculator;
import graphql.execution.instrumentation.Instrumentation;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.config.FragmentCounting;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.ProtectionConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener;

import java.util.ArrayList;
import java.util.List;

/**
 * The instrumentations of the {@code protection} limits. With {@code count-fragments: expanded} it is one,
 * {@link ExpandedLimits}. With {@code deduplicated} they are, in the order they run: the measurement for the
 * {@link GraphQLProtectionListener} beans (only when there is a bean), then the depth limit and the complexity limit
 * (each only when its limit is set). Without a listener bean the limits are {@link EnforcedLimits} and {@link ObserveOnlyLimits}.
 */
@Internal
public final class ProtectionInstrumentations {

    /** graphql-java's own default: a field costs 1 and its children. */
    private static final FieldComplexityCalculator UNWEIGHTED = (environment, childComplexity) -> 1 + childComplexity;

    private ProtectionInstrumentations() {
    }

    /**
     * @param protection the settings
     * @param calculator the application's complexity calculator, or {@code null} for one point per field
     * @param listeners  the listener beans, in bean order
     * @return the instrumentations to install, possibly none
     */
    public static List<Instrumentation> create(ProtectionConfiguration protection, @Nullable FieldComplexityCalculator calculator,
                                               List<GraphQLProtectionListener> listeners) {
        FieldComplexityCalculator weights = calculator == null ? UNWEIGHTED : calculator;
        ProtectionListeners notify = listeners.isEmpty() ? null : new ProtectionListeners(listeners);
        if (protection.getCountFragments() == FragmentCounting.EXPANDED) {
            return notify == null && protection.getMaxDepth() == 0 && protection.getMaxComplexity() == 0 ? List.of()
                    : List.of(ExpandedLimits.create(protection, calculator, notify));
        }
        List<Instrumentation> instrumentations = new ArrayList<>(3);
        if (notify != null) {
            instrumentations.add(notify.measuring(weights));
        }
        int maxDepth = protection.getMaxDepth();
        if (maxDepth > 0) {
            instrumentations.add(protection.isMaxDepthObserveOnly() ? ObserveOnlyLimits.depth(maxDepth)
                    : notify != null ? notify.depth(maxDepth) : EnforcedLimits.depth(maxDepth));
        }
        int maxComplexity = protection.getMaxComplexity();
        if (maxComplexity > 0) {
            instrumentations.add(protection.isMaxComplexityObserveOnly() ? ObserveOnlyLimits.complexity(maxComplexity, weights)
                    : notify != null ? notify.complexity(maxComplexity, weights) : EnforcedLimits.complexity(maxComplexity, weights));
        }
        return instrumentations;
    }

}

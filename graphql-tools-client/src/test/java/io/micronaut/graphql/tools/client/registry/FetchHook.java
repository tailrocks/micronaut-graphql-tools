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
package io.micronaut.graphql.tools.client.registry;

import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

/**
 * The code that {@link HookedObserver} runs each time the registry fetches the observers of the application, so that a spec can park or
 * observe the thread that is between the first check of the registry and its lock.
 */
@Singleton
@Requires(property = "registry.hook", value = "true")
public final class FetchHook {

    private volatile Runnable action = () -> { };

    /**
     * @param action what each new observer runs when it is created
     */
    public void set(Runnable action) {
        this.action = action;
    }

    void run() {
        action.run();
    }
}

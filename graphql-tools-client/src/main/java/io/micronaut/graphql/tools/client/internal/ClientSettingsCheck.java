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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.context.annotation.Context;
import io.micronaut.core.annotation.Internal;

/**
 * Creates the configuration of the subscriptions when the application context starts. The first subscription client would
 * create it otherwise, and a value that cannot be converted would fail only then. The other settings of the client are read
 * at the start already. The client module has this class of its own because it does not depend on the server module.
 */
@Internal
@Context
final class ClientSettingsCheck {

    ClientSettingsCheck(GraphQLClientConfiguration.Subscriptions subscriptions) {
    }
}

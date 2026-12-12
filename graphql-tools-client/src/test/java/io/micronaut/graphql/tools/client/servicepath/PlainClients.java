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
package io.micronaut.graphql.tools.client.servicepath;

import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Plain Micronaut clients of the services of the service path spec, the reference for what a GraphQL client does.
 */
@Singleton
public class PlainClients {

    @Inject
    @Client("shop")
    public HttpClient shop;

    @Inject
    @Client("bad")
    public HttpClient bad;

    @Inject
    @Client("${service-path.literal}")
    public HttpClient literal;
}

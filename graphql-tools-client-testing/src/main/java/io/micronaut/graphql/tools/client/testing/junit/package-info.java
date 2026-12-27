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
/**
 * The JUnit 5 extension of the stub server: {@link io.micronaut.graphql.tools.client.testing.junit.GraphQLStubExtension} starts one
 * server for a test class or one for each test, and injects it as a test method parameter. JUnit is a compile-only dependency of
 * the module, so only a test run that uses this package needs it.
 *
 * <p><b>Audience.</b> Public API, for test code. An application never uses it in production code.</p>
 *
 * <p>Every public type of this package is experimental: the kit is new, and its types may change, a record by getting more
 * components.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.client.testing.junit;

import org.jspecify.annotations.NullMarked;

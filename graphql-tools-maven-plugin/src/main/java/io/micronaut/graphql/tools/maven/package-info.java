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
 * The Maven plugin of the GraphQL code generator and bound-schema exporter: the {@code generate} goal
 * ({@link io.micronaut.graphql.tools.maven.GenerateMojo}) maps a {@code <configuration>} one to one onto the options of the
 * generator, writes the generated files, removes the files that an earlier run generated and the current run does not, skips a
 * run whose inputs did not change, and registers the generated source directory of the language with the project. The
 * {@code export-schema} goal ({@link io.micronaut.graphql.tools.maven.ExportSchemaMojo}) starts the application on its runtime
 * class path and writes the bound schema as SDL and introspection JSON. The {@code download-schema} goal
 * ({@link io.micronaut.graphql.tools.maven.DownloadSchemaMojo}) has no default phase: it asks a GraphQL endpoint for its schema by
 * introspection and writes it as SDL for the generation to read.
 *
 * <p><b>Audience.</b> Build-tool surface. The goals generate, verify, export-schema and download-schema and their parameters are supported; the
 * mojo classes are build-tool internals, not frozen for 1.0. Every
 * other type of the package is package-private. An application never has the plugin on its class path.</p>
 */
package io.micronaut.graphql.tools.maven;

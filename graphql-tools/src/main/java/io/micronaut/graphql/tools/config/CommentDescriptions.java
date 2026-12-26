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
package io.micronaut.graphql.tools.config;

/**
 * What the schema does with the {@code #} comment lines before a definition that has no {@code """} description, as the
 * value of {@code micronaut.graphql.tools.schema.comment-descriptions}. A {@code """} description is never changed.
 */
public enum CommentDescriptions {

    /**
     * The comment lines are the description as graphql-java reads them: the {@code #} is removed and nothing else, so a
     * line that starts with {@code ##}, trailing spaces and indentation stay, and a blank {@code #} line discards the
     * lines above it.
     */
    RAW,

    /**
     * The comment lines are the description as graphql-java-tools reads them: a line that starts with {@code ##} is
     * dropped, the spaces at the end of each line and the indentation that the lines share are removed, a blank {@code #}
     * line is an empty line, and a blank first and a blank last line are removed.
     */
    TRIMMED,

    /**
     * Comment lines are not descriptions.
     */
    NONE

}

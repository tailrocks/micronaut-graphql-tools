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
package example.tck;

import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import jakarta.inject.Singleton;

/** The fixtures of the TCK scenario {@code comment-descriptions}. */
public final class CommentDescriptionsScenario {

    private CommentDescriptionsScenario() {
    }

    @GraphQLType
    public static class CommentShelf {
        @GraphQLField
        public String name(String prefix) {
            return prefix + "shelf";
        }

        public String getTag() {
            return "tag";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "comment-descriptions")
    public static class Queries {

        public CommentShelf commentShelf() {
            return new CommentShelf();
        }
    }
}

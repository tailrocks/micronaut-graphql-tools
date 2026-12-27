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
package example.accessornames;

import example.accessornames.model.AccessorDevice;
import example.accessornames.model.AccessorEntry;
import example.accessornames.model.AccessorKeyword;
import example.accessornames.model.AccessorPhone;
import example.accessornames.model.AccessorTagged;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The names that Micronaut's introspection derives from an accessor differ from the schema names for some fields (getIOSVersion is the property
// IOSVersion, getUpper is upper). An application with generated open interfaces and models starts and answers them all, whoever implements the
// interface. iPadVersion is mapped with identifierMappings, which keeps working.
class AccessorNamesBindingTest {

    private static final Map<String, String> TAGGED = Map.of("iOSVersion", "iOSVersion", "aB", "aB", "Upper", "Upper");

    @Test
    void anApplicationBindsFieldsWhoseAccessorNamesAnotherProperty() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(
                "accessor-names.probe", "true",
                "micronaut.graphql.tools.schema.locations", "classpath:graphql/schema.graphqls,"
                        + "classpath:accessor-names-types/types.graphqls,classpath:accessor-names-query/query.graphqls",
                "micronaut.graphql.tools.strict", "false",
                "micronaut.graphql.tools.manifest.enabled", "false",
                "micronaut.graphql.tools.allow.inert-directives", "asInterface,open"))) {
            ExecutionResult result = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build()
                    .execute("{ accessorDevice { iOSVersion aB Upper X Uri URL xIndex iPad"
                            + "Version } accessorPhone { iOSVersion aB Upper } accessorTagged { __typename iOSVersion aB Upper } accessorKeyword { case title default new { name } } }");

            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
            Map<String, Object> data = result.getData();
            assertEquals(Map.of(
                "iOSVersion", "iOSVersion",
                "aB", "aB",
                "Upper", "Upper",
                "X", "X",
                "Uri", "Uri",
                "URL", "URL",
                "xIndex", "xIndex",
                "iPadVersion", "iPadVersion"), data.get("accessorDevice"));
            assertEquals(TAGGED, data.get("accessorPhone"));
            assertEquals(Map.of("case", "case", "title", "title", "default", List.of("default"),
                    "new", List.of(Map.of("name", "new"))), data.get("accessorKeyword"));
            assertEquals(Map.of("__typename", "AccessorPhone", "iOSVersion", "iOSVersion", "aB", "aB", "Upper", "Upper"),
                    data.get("accessorTagged"));
        }
    }

    static final class HandWrittenDevice implements AccessorDevice {
        @Override
        public String getIOSVersion() {
            return "iOSVersion";
        }
        @Override
        public String getAB() {
            return "aB";
        }
        @Override
        public String getUpper() {
            return "Upper";
        }
        @Override
        public String getX() {
            return "X";
        }
        @Override
        public String getUri() {
            return "Uri";
        }
        @Override
        public String getURL() {
            return "URL";
        }
        @Override
        public String getXIndex() {
            return "xIndex";
        }
        @Override
        public String getIpadVersion() {
            return "iPadVersion";
        }
    }

    @Singleton
    @Requires(property = "accessor-names.probe", value = "true")
    @GraphQLRootResolver
    static final class Queries {
        public AccessorDevice accessorDevice() {
            return new HandWrittenDevice();
        }

        public AccessorKeyword accessorKeyword() {
            AccessorEntry entry = new AccessorEntry();
            entry.setName("new");
            AccessorKeyword keyword = new AccessorKeyword();
            keyword.setCaseValue("case");
            keyword.setTitle("title");
            keyword.setDefaultValues(List.of("default"));
            keyword.setNewEntries(List.of(entry));
            return keyword;
        }

        public AccessorPhone accessorPhone() {
            AccessorPhone phone = new AccessorPhone();
            phone.setIOSVersion("iOSVersion");
            phone.setAB("aB");
            phone.setUpper("Upper");
            return phone;
        }

        public AccessorTagged accessorTagged() {
            return accessorPhone();
        }
    }
}

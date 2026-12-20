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
package example.fluent;

import example.generated.fluent.model.Country;
import example.generated.fluent.model.Region;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With {@code modelStyle} {@code BEAN} and {@code interfaceAccessors} {@code FLUENT} the generator writes the interface of a selected object
 * type with {@code id()} and {@code @AccessorsStyle(readPrefixes = "")}, and the models as beans. A hand-written record implements the
 * interface, and the runtime reads its fields through the introspection of the interface, not of the model style.
 */
class FluentInterfacesBindingTest {

    private static ApplicationContext context;
    private static GraphQL graphQL;

    @BeforeAll
    static void start() {
        context = ApplicationContext.run(Map.of(
                "fluent-interfaces.probe", "true",
                "micronaut.graphql.tools.schema.locations", "classpath:graphql/schema.graphqls,classpath:fluent-interfaces/schema.graphqls,classpath:fluent-interfaces/query.graphqls",
                "micronaut.graphql.tools.manifest.enabled", "false",
                "micronaut.graphql.tools.allow.inert-directives", "asFluentInterface,open"));
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build();
    }

    @AfterAll
    static void stop() {
        context.close();
    }

    @Test
    void aHandWrittenRecordThatImplementsTheFluentInterfaceResolvesItsFieldsAndItsBeanModel() {
        ExecutionResult result = graphQL.execute("{ countries { id name alpha2 active nickname tags region { name } } }");

        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        Map<String, Object> data = result.getData();
        assertEquals(List.of(
                        country("1", "Spain", "ES", true, "Iberia", List.of("eu"), "Europe"),
                        country("2", "Peru", "PE", false, null, List.of(), "South America")),
                data.get("countries"));
    }

    @Test
    void theGeneratedInterfaceIsFluentAndItsModelIsAMutableBean() throws NoSuchMethodException {
        assertTrue(Country.class.isInterface());
        assertEquals("", Country.class.getAnnotation(AccessorsStyle.class).readPrefixes()[0]);
        assertEquals("id", Country.class.getMethod("id").getName());
        assertEquals("active", Country.class.getMethod("active").getName());
        assertEquals("getName", Region.class.getMethod("getName").getName());
        assertEquals("setName", Region.class.getMethod("setName", String.class).getName());
    }

    private static Map<String, Object> country(String id, String name, String alpha2, boolean active, String nickname, List<String> tags,
                                                String region) {
        Map<String, Object> country = new HashMap<>();
        country.put("id", id);
        country.put("name", name);
        country.put("alpha2", alpha2);
        country.put("active", active);
        country.put("nickname", nickname);
        country.put("tags", tags);
        country.put("region", Map.of("name", region));
        return country;
    }

    /** The hand-written class: a record, in one line, with no getters. */
    record CountryRecord(String id, String name, String alpha2, boolean active, @Nullable String nickname, List<String> tags,
                         Region region) implements Country {
    }

    @Singleton
    @Requires(property = "fluent-interfaces.probe", value = "true")
    @GraphQLRootResolver
    static final class Queries {
        public List<Country> countries() {
            return List.of(
                    new CountryRecord("1", "Spain", "ES", true, "Iberia", List.of("eu"), new Region("Europe")),
                    new CountryRecord("2", "Peru", "PE", false, null, List.of(), new Region("South America")));
        }
    }
}
